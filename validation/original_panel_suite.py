"""Select original panel entries, inspect real desktop controls, and independently check their native changes."""
import argparse
import base64
import csv
from collections import defaultdict
from hashlib import sha256
import json
from pathlib import Path
import sys
from uuid import uuid4

from verify_pvf import Archive, verify
from resource_design_audit import Case, archive_bytes
from resource_panel_report import write_html_report
from real_legacy_panels import legacy_fixture
from real_resource_panels import ROOT
sys.path.insert(0,str(ROOT/'tools'))
from check_product import run


def catalog():
    with (ROOT/'docs/resource-panel-coverage.tsv').open(encoding='utf-8') as f:
        return list(csv.DictReader(f,delimiter='\t'))


def default_requests(sample):
    picked={}
    for r in catalog():
        if r['record']=='candidate':
            key=r['group_or_suffix']
            picked.setdefault(key,(r['sample'],r['sample_path_or_sha256']))
    requests=[]
    for kind,(owner,path) in picked.items():
        if owner==sample:
            requests.append(['dungeon' if kind=='dgn' else kind,path,'角色定义' if kind=='character' else ''])
            if kind=='character': requests.append([kind,path,'职业成长'])
    return requests


def prepare(args):
    output=args.output.resolve()
    if not output.is_relative_to(ROOT/'build') or output.exists():
        raise ValueError('Use a fresh output path inside this worktree build/')
    rows=default_requests(args.sample) if not args.requests else json.loads(args.requests.read_text(encoding='utf-8'))
    if not rows: raise ValueError('No requested resource paths')
    source=Archive.read(args.archive.resolve())
    digest=sha256(source.data).hexdigest()
    expected=next(r['sample_path_or_sha256'] for r in catalog() if r['record']=='archive' and r['sample']==args.sample)
    if digest!=expected: raise ValueError('Original archive differs from inventory baseline')
    entries={e.path:e for e in source.entries}
    paths=list(dict.fromkeys(r[1] for r in rows))
    for path in list(paths):
        if path not in entries: raise ValueError('Missing original: '+path)
        if '(' in path or path.endswith('.bak'):
            peer=path.rsplit('(',1)[0] if '(' in path else path[:-4]
            if peer in entries and peer not in paths: paths.append(peer)
    if 'stringtable.bin' in entries and 'stringtable.bin' not in paths:
        paths.append('stringtable.bin')
    control=next(e.path for e in source.entries if e.path not in paths and e.path.isascii() and 0<e.length<4096)
    paths.append(control)
    selected=[entries[p] for p in paths]
    content={e.path:source.plaintext(e) for e in selected}
    raw=legacy_fixture(source,selected) if source.format=='LEGACY' else archive_bytes(content,source.format=='UUID',{e.path:e.raw_path for e in selected})
    output.mkdir(parents=True)
    subset=output/'original-entries.pvf'
    subset.write_bytes(raw)
    check=Archive.read(subset)
    assert all(check.plaintext(e)==content[e.path] for e in check.entries)
    metadata=dict(sample=args.sample,container=source.format,original_archive=str(source.path),original_sha256=digest,
                  requests=rows,control=control,fixture_sha256=sha256(raw).hexdigest(),
                  payloads={p:sha256(b).hexdigest() for p,b in content.items()})
    (output/'source.json').write_text(json.dumps(metadata,ensure_ascii=False,indent=2),encoding='utf-8')
    print(args.sample,len(rows),'panel requests,',len(paths),'original entries',len(raw),'bytes',flush=True)


def write_tsv(cases,dest):
    with dest.open('x',encoding='utf-8',newline='\n') as f:
        for c in cases:
            print(c.panel,c.path,c.row,c.col,c.before,c.after,c.view,sep='\t',file=f)


def inspect(args):
    root=args.output.resolve()
    meta=json.loads((root/'source.json').read_text(encoding='utf-8'))
    items=[Case(panel,path,0,0,'','',view) for panel,path,view in meta['requests']]
    def cases(_,dest):
        write_tsv(items,dest)
        return -1
    target=root/('inspect-'+uuid4().hex[:7])
    run(args.product.resolve()/'app',target,'smoke',root/'original-entries.pvf',resource_design=True,
        resource_suite=(cases,lambda src,res:None))
    (root/'cells.tsv').write_bytes((target/'smoke-results/visible-cells.tsv').read_bytes())



def select(args):
    from original_field_audit import choose
    root=args.output.resolve()
    source=Archive.read(root/'original-entries.pvf')
    entries={e.path:e for e in source.entries}
    groups=defaultdict(list)
    with (root/'cells.tsv').open(encoding='utf-8') as stream:
        for panel,path,view,row,col,heading,before in csv.reader(stream,delimiter='\t'):
            decode=lambda s:base64.b64decode(s).decode('utf-8')
            groups[panel,path,view].append(dict(panel=panel,path=path,view=view,row=int(row),col=int(col),
                                                field=decode(heading),before=decode(before)))
    table=source.plaintext(entries["stringtable.bin"]) if "stringtable.bin" in entries else None
    selected=[];missing=[]
    for (panel,path,view),cells in groups.items():
        body=source.plaintext(entries[path])
        spec=choose([c for c in cells if c['row']>=0],body,table)
        if spec:selected.append(spec)
        else:missing.append([panel,path,view,cells[0]['before'][:190]])
    (root/'edits.json').write_text(json.dumps(selected,ensure_ascii=False),encoding='utf-8')
    (root/'needs-case.json').write_text(json.dumps(missing,ensure_ascii=False,indent=2),encoding='utf-8')
    print(root.name,len(selected),'native field targets;',len(missing),'need targeted cases',flush=True)


def exercise(args):
    from original_field_audit import exact_changed
    root=args.output.resolve()
    meta=json.loads((root/'source.json').read_text(encoding='utf-8'))
    targets=json.loads((root/'edits.json').read_text(encoding='utf-8'))
    if args.only:
        allowed=set(args.only.split(','))
        targets=[s for s in targets if s['panel'] in allowed]
    if args.start or args.limit:targets=targets[args.start:args.start+args.limit if args.limit else None]
    if not targets:raise ValueError('No original field targets in this selection')
    keys=['panel','path','row','col','before','after','view']
    target=root/('edit-'+uuid4().hex[:8])
    def cases(_,dest):
        write_tsv([Case(*(s[k] for k in keys)) for s in targets],dest)
        return 10
    def audit(src,results):
        original=Archive.read(src)
        exported=Archive.read(results/'edited.pvf')
        source_entries={e.path:e for e in original.entries}
        output_entries={e.path:e for e in exported.entries}
        failed_file=results/'resource-design-failures.tsv'
        failed=[line.split('\t') for line in failed_file.read_text(encoding='utf-8').splitlines()] if failed_file.exists() else []
        failures={tuple(fields[:3]) for fields in failed}
        selected=[s for s in targets if (s['panel'],s['path'],s['view']) not in failures]
        ui=[line.split('\t') for line in (results/'resource-design-reopened.tsv').read_text(encoding='utf-8').splitlines()]
        history=[line.split('\t') for line in (results/'resource-design-history.tsv').read_text(encoding='utf-8').splitlines()]
        if len(ui)!=len(selected) or len(history)!=len(selected):raise ValueError('Incomplete desktop result')
        per_path=defaultdict(list)
        for s in selected:per_path[s['path']].append(s)
        expected={}
        for path,specs in per_path.items():
            old=original.plaintext(source_entries[path]);new=exported.plaintext(output_entries[path])
            try:expected[path]=exact_changed(old,new,specs)
            except ValueError as ex:raise ValueError(f'{path}: {ex}') from ex
        checked=verify(original,exported,expected)
        items=[]
        for i,s in enumerate(selected):
            panel,path,old,new=[s[k] for k in ('panel','path','before','after')]
            if ui[i]!=[panel,path,old,new,new] or history[i]!=[panel,path,old,new]:raise ValueError(path+' UI history mismatch')
            picture=f'reopened-panels/{i+1:02d}-{panel}.png'
            if not (results/picture).exists():raise ValueError('Missing '+picture)
            items.append(dict(panel=panel,path=path,view=s['view'],field=s['field'],before=old,undo_observed=old,redo_observed=new,
                              undo_redo_exercised=True,draft=new,reopened=new,screenshot=picture,
                              original_body_sha256=meta['payloads'][path],verified_export_body_sha256=sha256(expected[path]).hexdigest()))
        report=dict(container=meta['container'],original_archive=meta['original_archive'],original_sha256=meta['original_sha256'],
                    fixture_sha256=meta['fixture_sha256'],container_verification=checked,cases=items,failed_cases=failed)
        (results/'resource-design-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
        write_html_report(results,report)
        print(f'{meta["sample"]}: {len(items)} verified, {len(failed)} failed',flush=True)
    run(args.product.resolve()/'app',target,'smoke',root/'original-entries.pvf',resource_design=True,resource_suite=(cases,audit))



def main():
    p=argparse.ArgumentParser(description=__doc__)
    cmd=p.add_subparsers(dest='action',required=True)
    make=cmd.add_parser('prepare')
    make.add_argument('--sample',required=True)
    make.add_argument('--archive',type=Path,required=True)
    make.add_argument('--requests',type=Path)
    exercise_args=cmd.add_parser('exercise')
    exercise_args.add_argument('--only')
    exercise_args.add_argument('--start',default=0,type=int)
    exercise_args.add_argument('--limit',default=0,type=int)
    for sub in (make,cmd.add_parser('inspect'),cmd.add_parser('select'),exercise_args):
        sub.add_argument('--output',type=Path,required=True)
        sub.add_argument('--product',type=Path,default=ROOT/'pvf-product/build/product/PVFStudio-0.15.27')
    args=p.parse_args()
    {'prepare':prepare,'inspect':inspect,'select':select,'exercise':exercise}[args.action](args)


if __name__=='__main__':main()
