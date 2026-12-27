"""Replay real ResourceDesignSmoke baselines on one product snapshot and compare complete PVF exports."""
import argparse
import concurrent.futures
import csv
import hashlib
import json
import shutil
import struct
import sys
import traceback
import zlib
from dataclasses import dataclass
from pathlib import Path
from original_panel_suite import ROOT,run
from resource_panel_report import write_html_report
from verify_pvf import Archive


def digest(path):
    with path.open('rb') as stream:return hashlib.file_digest(stream,'sha256').hexdigest()


def identical(a,b):
    with a.open('rb') as left,b.open('rb') as right:
        while True:
            part=left.read(1024*1024)
            if part!=right.read(1024*1024):return False
            if not part:return True


def require(ok,reason):
    if not ok:raise ValueError(reason)


def read_tsv(path):
    return [line.split('\t') for line in path.read_text(encoding='utf-8-sig').splitlines()]


def compare_rows(rows,expected,label):
    require(len(rows)==len(expected),f'{label}: {len(rows)} rows, expected {len(expected)}')
    for i,(left,right) in enumerate(zip(rows,expected),1):
        require(left==right,f'{label} row {i}: {left!r} != {right!r}')


def png(path):
    with path.open('rb') as image:
        require(image.read(8)==b'\x89PNG\r\n\x1a\n',f'Invalid screenshot: {path}')
        count=0;size=None
        while True:
            n=struct.unpack('>I',image.read(4))[0]
            tag=image.read(4);chunk=image.read(n)
            require(struct.unpack('>I',image.read(4))[0]==zlib.crc32(tag+chunk),f'PNG CRC at {path}')
            if tag==b'IHDR':size=struct.unpack('>II',chunk[:8])
            if tag==b'IDAT':count+=n
            if tag==b'IEND':break
        require(size and min(size)>0 and count>0,f'Empty screenshot {path}')
        return size


@dataclass
class Batch:
    report: Path
    payload: dict
    checked: dict
    fixture: Path
    reference: Path
    source_cases: Path
    cases: list
    history: list
    reopened: list
    key: str


def baseline(path):
    data=json.loads(path.read_text(encoding='utf-8-sig'))
    certified=data.get('container_verification') or data.get('verification') or data
    require(certified['status']=='passed' and not data.get('failed_cases') and not data.get('failures'),f'Unverified {path}')
    case_file=path.parent.parent/'resource-design-cases.tsv'
    if not case_file.is_file():
        require(data.get('cases') and all('before_panel' in c for c in data['cases']),f'Missing original cases TSV: {path}')
        return None
    fixture=Path(certified['input']);reference=Path(certified['output'])
    require(digest(fixture)==certified['input_sha256'],f'Input digest differs: {fixture}')
    require(digest(reference)==certified['output_sha256'],f'Prior export digest differs: {reference}')
    roster=read_tsv(case_file)
    hist=[];opened=[]
    for i,line in enumerate(roster):
        require(len(line) in (6,7),f'Malformed original case {i+1} in {case_file}')
        panel,entry,_,_,before,after,*_=line
        hist.append([panel,entry,before,after])
        opened.append([panel,entry,before,after,after])
    compare_rows(read_tsv(path.parent/'resource-design-history.tsv'),hist,str(path)+' baseline history')
    compare_rows(read_tsv(path.parent/'resource-design-reopened.tsv'),opened,str(path)+' baseline reopen')
    if 'cases' not in data:
        source=Archive.read(fixture);export=Archive.read(reference)
        source_index={e.path:e for e in source.entries};export_index={e.path:e for e in export.entries}
        data['cases']=[dict(panel=panel,path=entry,before=old,reopened=after,
                            original_body_sha256=hashlib.sha256(source.plaintext(source_index[entry])).hexdigest(),
                            verified_export_body_sha256=hashlib.sha256(export.plaintext(export_index[entry])).hexdigest())
                       for panel,entry,old,after in hist]
        provenance=fixture.parent/'source.json'
        if provenance.exists():
            meta=json.loads(provenance.read_text(encoding='utf8'))
            data['original_archive']=meta.get('original_archive',meta.get('original',meta.get('source')))
            data['original_sha256']=meta.get('original_sha256',meta.get('sha256'))
    require(len(data['cases'])==len(roster),f'Case count differs: {path}')
    for i,(item,row) in enumerate(zip(data['cases'],hist),1):
        require([item['panel'],item['path'],str(item['before']),str(item.get('reopened',item.get('after')))]==row,
                f'Prior report differs from its controls at {path} row {i}')
        png(path.parent/item.get('screenshot',f'reopened-panels/{i:02d}-{row[0]}.png'))
    parts=path.parent.parent.relative_to(ROOT/'build').parts
    return Batch(path,data,certified,fixture,reference,case_file,roster,hist,opened,'__'.join(parts))


def replay(batch,product,jar_hash,out,existing=False):
    jar=product/'app/lib/pvf-studio.jar'
    require(digest(jar)==jar_hash,'Product snapshot changed before run')
    controls=[row[:] for row in batch.cases]
    migrations=[]
    for row in controls:
        if row[:6]==['catalog-dungeon-revision','dungeon/southerndale/table/southerndale.tbl','1','1','42.82f','43.82f'] and not any(row[6:]):
            # Type and 14-column parameter rows now have distinct pages. The first source float is unchanged.
            row[2]='0';row[6:]=['revision table · 1 · 数值']
            migrations.append(dict(panel=row[0],path=row[1],original=['1','1',''],current=[row[2],row[3],row[6]]))
    def cases(src,dest):
        require(digest(src)==batch.checked['input_sha256'],f'Replay input changed: {src}')
        if migrations:
            with dest.open('x',encoding='utf8',newline='\n') as stream:
                for row in controls:stream.write('\t'.join(row)+'\n')
        else:shutil.copyfile(batch.source_cases,dest)
        return 10
    def audit(src,result):
        compare_rows(read_tsv(out/'resource-design-cases.tsv'),controls,'actual controls supplied to product')
        fail=result/'resource-design-failures.tsv'
        require(not fail.exists() or not fail.read_text(encoding='utf8').strip(),
                fail.read_text(encoding='utf8') if fail.exists() else '')
        compare_rows(read_tsv(result/'resource-design-history.tsv'),batch.history,'fresh undo/redo')
        compare_rows(read_tsv(result/'resource-design-reopened.tsv'),batch.reopened,'fresh draft and independently reopened PVF')
        fields_file=result/'resource-design-fields.tsv'
        field_names=fields_file.read_text(encoding='utf8').splitlines() if fields_file.exists() else []
        if fields_file.exists():require(len(field_names)==len(controls),'Missing freshly observed field labels')
        new=result/'edited.pvf'
        require(digest(src)==batch.checked['input_sha256'],f'Input changed during replay: {src}')
        require(digest(new)==batch.checked['output_sha256'] and identical(batch.reference,new),
                f'Export differs: expected {batch.checked["output_sha256"]}, exported {digest(new)}, input {src}')
        require(digest(jar)==jar_hash,'Product snapshot changed during run')
        items=[]
        for i,(prior,expected,control) in enumerate(zip(batch.payload['cases'],batch.reopened,controls),1):
            panel,path,old,after,observed=expected
            image=f'reopened-panels/{i:02d}-{panel}.png'
            size=png(result/image)
            original_image=batch.report.parent/prior.get('screenshot',image)
            items.append(dict(prior,panel=panel,path=path,view=control[6] if len(control)>6 else '',before=old,
                              undo_observed=old,redo_observed=after,undo_redo_exercised=True,draft=after,reopened=observed,
                              field=field_names[i-1] if field_names else prior.get('field',''),baseline_field=prior.get('field',''),
                              screenshot=image,screenshot_dimensions=size,screenshot_sha256=digest(result/image),
                              baseline_screenshot_sha256=digest(original_image),
                              original_body_sha256=prior.get('original_body_sha256',prior.get('body_sha256')),
                              verified_export_body_sha256=prior.get('verified_export_body_sha256',prior.get('exported_body_sha256'))))
        checked=dict(batch.checked,input=str(src),output=str(new),output_sha256=digest(new))
        report=dict(container=checked.get('format'),original_archive=batch.payload.get('original_archive',batch.payload.get('original')),
                    original_sha256=batch.payload.get('original_sha256',batch.payload.get('sha256')),fixture_sha256=checked['input_sha256'],
                    container_verification=checked,product_jar_sha256=jar_hash,baseline_report=str(batch.report),
                    complete_export_byte_comparison=True,case_file_sha256=digest(batch.source_cases),
                    replayed_case_file_sha256=digest(out/'resource-design-cases.tsv'),control_migrations=migrations,
                    cases=items,failed_cases=[])
        (result/'resource-design-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
        write_html_report(result,report)
    if existing:
        require("PVF_STUDIO_RESOURCE_DESIGN_SMOKE_OK" in (out/'smoke.log').read_text(encoding='utf8',errors='replace').splitlines(),
                f'Product did not complete desktop run: {out}')
        audit(batch.fixture,out/'smoke-results')
    else:run(product/'app',out,'smoke',batch.fixture,resource_design=True,resource_suite=(cases,audit))
    return out/'smoke-results/resource-design-verified.json'


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    sources=parser.add_mutually_exclusive_group()
    sources.add_argument('--from-table',type=Path,nargs='?',const=ROOT/'docs/resource-panel-ui-acceptance.tsv')
    sources.add_argument('--evidence-list',type=Path,default=ROOT/'build/round2-evidence-inputs.txt')
    parser.add_argument('--product',type=Path,required=True)
    parser.add_argument('--output',type=Path)
    parser.add_argument('--expect-jar-sha256')
    parser.add_argument('--jobs',type=int,default=4,choices=range(1,6))
    parser.add_argument('--only',action='append',default=[],help='Select matching report path fragments')
    parser.add_argument('--preflight',action='store_true',help='Check all stored case, input, output and screenshot evidence without starting a JVM')
    parser.add_argument('--audit-existing',action='store_true',help='Recheck the completed desktop outputs of a recorded replay with its identical product jar')
    args=parser.parse_args()
    if args.from_table:
        with args.from_table.open(encoding='utf-8-sig') as f:paths=[r['report'] for r in csv.DictReader(f,delimiter='\t')]
    else:paths=args.evidence_list.read_text(encoding='utf-8-sig').splitlines()
    reports=list(dict.fromkeys((ROOT/p).resolve() for p in paths if p.strip()))
    if args.only:reports=[p for p in reports if any(x in p.as_posix() for x in args.only)]
    require(reports,'No baseline reports selected')
    product=args.product.resolve();jar=digest(product/'app/lib/pvf-studio.jar')
    if args.expect_jar_sha256:require(jar==args.expect_jar_sha256.lower(),'Unexpected product jar digest')
    batches=[];skipped=[]
    for report in reports:
        batch=baseline(report)
        if batch:batches.append(batch)
        else:skipped.append(str(report))
    print(f'{len(batches)} regular batches, {sum(len(b.cases) for b in batches)} cases, {len(skipped)} specialized reports. Jar {jar}',flush=True)
    if args.preflight:return
    require(args.output is not None,'Supply a fresh output directory for replay')
    out=args.output.resolve()
    require(out.is_relative_to(ROOT/'build'),'Output must be under this worktree build/')
    if args.audit_existing:
        saved=json.loads((out/'replay-summary.json').read_text(encoding='utf8'))
        require(saved['product_jar_sha256']==jar,'Published run recorded a different jar')
    else:
        require(not out.exists(),'Select a fresh directory for a desktop replay')
        require(shutil.disk_usage(ROOT).free>sum(i.reference.stat().st_size for i in batches),'Insufficient space for PVF exports')
        out.mkdir(parents=True)
    passed=[];failed=[]
    report=dict(product_jar_sha256=jar,verified=passed,failures=failed,specialized_drivers=skipped)
    summary=out/('replay-reaudited.json' if args.audit_existing else 'replay-summary.json')
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.jobs) as pool:
        pending={pool.submit(replay,b,product,jar,out/b.key,args.audit_existing):b for b in sorted(batches,key=lambda b:-len(b.cases))}
        for future in concurrent.futures.as_completed(pending):
            b=pending[future]
            try:passed.append(str(future.result()))
            except Exception as error:
                print(f'FAIL {b.key}: {error}',flush=True)
                failed.append(dict(baseline=str(b.report),reason=str(error),traceback=traceback.format_exc(),directory=str(out/b.key)))
            summary.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    require(not failed,f'{len(failed)} batch failures. See {summary}')
    (out/'verified-reports.txt').write_text(''.join(Path(p).relative_to(ROOT).as_posix()+'\n' for p in sorted(passed)),encoding='utf8')

if __name__=='__main__':main()
