"""Authoring fragments retain native B0 words until a validated rich-text original is explicitly imported."""
import argparse
import hashlib
import json
import re
import struct
import sys
from pathlib import Path
from remaining_variant_cases import inventory, read_selected, run as run_recovery
from resource_design_audit import Case, archive_bytes
from verify_pvf import Archive, verify

ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'tools'))
from check_product import run

KIND='author-reference-fragment'
NAMES=('apc function history','how to edit key','destination select','apc function & use','apc tool info',
       'apc bug report','how to edit ai','death tower bug report','apc suggestion','on off skill list',
       'how to edit aic','apc knowhow & attention')
PATHS=['aicharacter/doc/'+name+'.rtf' for name in NAMES]
DONOR=PATHS[5]


def original_cases(bodies):
    table=bodies['stringtable.bin']
    by_word={}
    def slot(index):
        lo,hi=struct.unpack_from('<II',table,4+4*index)
        return table[4+lo:4+hi]
    for i in range(struct.unpack_from('<I',table)[0]):
        if slot(i)==b'[level]':
            by_word[b'[level]']=i
            break
    cases=[]
    expected={}
    for path in PATHS:
        raw=bodies[path]
        assert raw.startswith(b'\xb0\xd0') and (len(raw)-2)%5==0
        words=list(struct.iter_unpack('<Bi',raw[2:]))
        if not words:
            expected[path]=raw+struct.pack('<Bi',2,42)
            cases.append(Case(KIND,path,1,2,'','42'))
            continue
        matches=[(i,v) for i,(t,v) in enumerate(words) if t==2]
        if matches:
            i,before=matches[0]
            after=before+1
            replacement=struct.pack('<i',after)
        else:
            assert len(words)==1 and words[0][0]==5
            i,before,after=0,slot(words[0][1]).decode('ascii')[1:-1],'level'
            replacement=struct.pack('<i',by_word[b'[level]'])
        off=2+i*5+1
        expected[path]=raw[:off]+replacement+raw[off+4:]
        cases.append(Case(KIND,path,i+1,2,str(before),str(after)))
    return cases,expected


def execute(product,source,donor,output):
    baseline=inventory()
    bodies=read_selected(source,set(PATHS+['stringtable.bin']),baseline['70S2'])
    rich=read_selected(donor,{DONOR},baseline['DNFS1C2'])[DONOR]
    if not rich.startswith(b'{\\rtf1') or not re.search(rb'\\deff0\b',rich):
        raise ValueError('C2 source is missing its original RTF header/font index')
    cases,expected=original_cases(bodies)
    output.mkdir(parents=True)
    fixture=output/'original-entries.pvf'
    fixture.write_bytes(archive_bytes(bodies,True))
    donor_pvf=output/'C2-reference.pvf'
    donor_pvf.write_bytes(archive_bytes({DONOR:rich},True))

    def suite(_,target):
        with target.open('x',encoding='utf8',newline='\n') as file:
            for c in cases:print(c.panel,c.path,c.row,c.col,c.before,c.after,sep='\t',file=file)
        return 10

    def audit(archive,results):
        errors=results/'resource-design-failures.tsv'
        if errors.exists():raise ValueError(errors.read_text(encoding='utf8'))
        checked=verify(Archive.read(archive),Archive.read(results/'edited.pvf'),expected)
        observed=(results/'resource-design-reopened.tsv').read_text(encoding='utf8').splitlines()
        history=(results/'resource-design-history.tsv').read_text(encoding='utf8').splitlines()
        details=[]
        for i,c in enumerate(cases,1):
            assert observed[i-1].split('\t')==[KIND,c.path,c.before,c.after,c.after]
            assert history[i-1].split('\t')==[KIND,c.path,c.before,c.after]
            img=f'reopened-panels/{i:02d}-{KIND}.png'
            assert (results/img).is_file()
            details.append(dict(panel=KIND,path=c.path,before=c.before,after=c.after,reopened=c.after,screenshot=img,
                                original_body_sha256=hashlib.sha256(bodies[c.path]).hexdigest(),
                                verified_export_body_sha256=hashlib.sha256(expected[c.path]).hexdigest()))
        (results/'author-reference-verified.json').write_text(json.dumps(dict(original=str(source),
                  original_sha256=baseline['70S2'],verification=checked,cases=details),ensure_ascii=False,indent=2),encoding='utf8')

    run(product/'app',output/'edits','smoke',fixture,resource_design=True,resource_suite=(suite,audit))
    with (output/'repair-cases.tsv').open('x',encoding='utf8',newline='\n') as file:
        print(KIND,DONOR,2,'保留原生参考片段',donor_pvf.name,'rich-text',2,'0',0,sep='\t',file=file)
    def restored(root,results):
        checked=verify(Archive.read(fixture),Archive.read(results/'edited.pvf'),{DONOR:rich})
        observed=(results/'variant-reopened.tsv').read_text(encoding='utf8').splitlines()
        assert observed==['\t'.join([stage,DONOR,KIND,'rich-text','0'])for stage in ('draft','export')]
        assert (results/f'1-{KIND}.png').is_file()
        report=dict(checked,source_archive=str(source),source_sha256=baseline['70S2'],donor_archive=str(donor),
                    donor_sha256=baseline['DNFS1C2'],cases=[dict(path=DONOR,before_panel=KIND,reopened_panel='rich-text',
                    before='保留原生参考片段',undo='保留原生参考片段',redo=donor_pvf.name,reopened='0',sha256=hashlib.sha256(rich).hexdigest())])
        (results/'variant-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    run_recovery(output,product/'app','import',restored)
    for archive,name in ((source,'70S2'),(donor,'DNFS1C2')):
        with archive.open('rb') as f:assert hashlib.file_digest(f,'sha256').hexdigest()==baseline[name]


if __name__=='__main__':
    ap=argparse.ArgumentParser(description=__doc__)
    for name in ('product','source','donor','output'):ap.add_argument('--'+name,type=Path,required=True)
    a=ap.parse_args()
    if a.output.exists() or not a.output.resolve().is_relative_to(ROOT/'build'):ap.error('Use a fresh subdirectory of build/')
    execute(a.product.resolve(),a.source.resolve(),a.donor.resolve(),a.output.resolve())
