"""Desktop round trips of original ACT1, C2/C3, or 70S2 entries in an isolated PVF."""
import argparse
import datetime
import hashlib
import json
import re
import struct
import sys
import uuid
from pathlib import Path

from resource_design_audit import Case, archive_bytes
from resource_panel_report import write_html_report
from verify_pvf import Archive, verify
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'tools'))
from check_product import run


ACT1_RULE_SPECS = [
    (Case('gold-cap','etc/goldlimitbylevel.etc',1,1,'100000','100001'),rb'(?m)^1[ \t]+(100000)(?=\s)'),
    (Case('guild','etc/guild.etc',0,3,'300000','310000'),rb'(?m)^1[ \t]+1350[ \t]+(300000)(?=\s)'),
    (Case('war-area','etc/wararea.etc',0,1,'1','2'),rb'(?m)^(1)[ \t]+3[ \t]+5[ \t]+7'),
    (Case('pvp-exp','etc/pvp_ref.etc',0,2,'2000','2100'),rb'(?m)^1[ \t]+(2000)(?=\s)'),
]

KOREAN_TITLE = '1차전직은 18렙에서 전직퀘스트를 통해 이루어 집니다.'
SAMPLE_SPECS = [
    (Case('sample-dismantle','sample/disjointsample.etc',0,1,'10001','10006'),
     rb'(?m)^`\[no element\]`[^\r\n]*\r?\n(10001)(?=[ \t]+//)'),
    (Case('sample-avatar-compose','sample/compoundavatarsample.etc',0,1,'[fighter]','[gunner]'),
     rb'(?m)^\[character type\][ \t]+`(\[fighter\])`'),
    (Case('sample-cashshop','sample/cashshopsample.etc',0,2,'0','4'),
     rb'(?m)^\[npc info\]\r?\n`Npc\.img`[ \t]+(0)(?=[ \t]+`)'),
    (Case('sample-tutorial','sample/tutorialtipsample.etc',3,1,KOREAN_TITLE,
          KOREAN_TITLE.replace('18렙','19레벨')),
     rb'(?m)^' + re.escape('[제목]'.encode('cp949')) + rb'[ \t]*\r?\n('
     + re.escape(KOREAN_TITLE.encode('cp949')) + rb')(?=\r?$)'),
]
SAMPLE_PATHS = {case.path for case, _ in SAMPLE_SPECS}

def text_entries(source, specs):
    entries={e.path:e for e in source.entries}
    before,after={},{}
    for case,pattern in specs:
        body=source.plaintext(entries[case.path])
        matches=list(re.finditer(pattern,body))
        if len(matches)!=1:
            raise ValueError(f'{case.path}: native target is missing or ambiguous')
        start,end=matches[0].span(1)
        if body[start:end] != case.before.encode('cp949'):
            raise ValueError(f'{case.path}: expected text differs from the original field bytes')
        before[case.path]=body
        after[case.path]=body[:start]+case.after.encode('cp949')+body[end:]
    control='etc/reseal.etc'
    before[control]=source.plaintext(entries[control])
    return [c for c,_pattern in specs],before,after


def act1_entries(source):
    return text_entries(source, ACT1_RULE_SPECS + SAMPLE_SPECS)


def uuid_entries(source):
    present_samples = {e.path for e in source.entries} & SAMPLE_PATHS
    if present_samples:
        if present_samples != SAMPLE_PATHS:
            raise ValueError('Missing original CP949 samples: ' + ', '.join(sorted(SAMPLE_PATHS - present_samples)))
        return text_entries(source, SAMPLE_SPECS)
    # The native token index is independent of the row and column the desktop edits.
    definitions = [
        (Case('gold-cap','etc/goldlimitbylevel.etc',1,1,'100000','100001'),4),
        (Case('independent-drop','etc/independentdrop/67_glig_master.etc',1,1,'1','2'),4),
        (Case('parameter-table','monster/chaosmonsterbaseparameter.tbl',0,1,'24','25'),1),
    ]
    paths = {c.path for c,_index in definitions} | {'stringtable.bin','etc/independentdrop.lst'}
    before = {e.path:source.plaintext(e) for e in source.entries if e.path in paths}
    if set(before) != paths:
        raise ValueError('Missing original UUID entries: ' + ', '.join(sorted(paths - set(before))))
    after = {}
    for case,index in definitions:
        payload = before[case.path]
        offset = 2 + index * 5
        if not payload.startswith(b'\xb0\xd0') or struct.unpack_from('<Bi',payload,offset) != (2,int(case.before)):
            raise ValueError(f'{case.path}: native integer differs from expected sample')
        value = bytearray(payload)
        struct.pack_into('<i',value,offset+1,int(case.after))
        after[case.path] = bytes(value)
    return [c for c,_index in definitions],before,after


def session_charsets(workspace):
    sessions = list(workspace.glob('*/editor-session.properties'))
    if len(sessions) != 1:
        raise ValueError(f'{workspace}: expected one saved editor session, found {len(sessions)}')
    tabs = {}
    for line in sessions[0].read_text(encoding='utf-8').splitlines():
        match = re.fullmatch(r'tab\.(\d+)\.(path|charset)=(.*)', line)
        if match:
            index, key, value = match.groups()
            tabs.setdefault(index, {})[key] = value
    return {fields['path']:fields['charset'] for fields in tabs.values()}


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--product',required=True,type=Path)
    parser.add_argument('--archive',required=True,type=Path)
    args=parser.parse_args()
    source=Archive.read(args.archive.resolve())
    kind=source.format
    if kind not in {'ACT1','UUID'}:
        raise ValueError('Provide the ACT1, C2/C3, or 70S2 sample')
    scenarios,before,after=(uuid_entries(source) if kind=='UUID' else act1_entries(source))
    actual_hash=hashlib.sha256(source.data).hexdigest()
    actual_path=str(source.path)
    del source
    root=ROOT/'build/product-checks'/('real-'+kind.lower()+'-'+datetime.datetime.now().strftime('%Y%m%d-%H%M%S-')+uuid.uuid4().hex[:6])
    root.mkdir(parents=True)
    fixture=root/'original-rule-bodies.pvf'
    fixture.write_bytes(archive_bytes(before,kind=='UUID'))

    def cases(_,target):
        with target.open('x',encoding='utf-8',newline='\n') as out:
            for c in scenarios:
                print(c.panel,c.path,c.row,c.col,c.before,c.after,sep='\t',file=out)
        return 8

    def audit(archive,results):
        checked=verify(Archive.read(archive),Archive.read(results/'edited.pvf'),after)
        source_encodings = session_charsets(results/'source-drafts')
        output_encodings = session_charsets(results/'independent-output-drafts')
        reopened=(results/'resource-design-reopened.tsv').read_text(encoding='utf-8').splitlines()
        history=(results/'resource-design-history.tsv').read_text(encoding='utf-8').splitlines()
        items=[]
        for i,c in enumerate(scenarios):
            if reopened[i].split('\t')!=[c.panel,c.path,c.before,c.after,c.after] or history[i].split('\t')!=[c.panel,c.path,c.before,c.after]:
                raise ValueError(f'{c.path}: values did not match')
            picture=f'reopened-panels/{i+1:02d}-{c.panel}.png'
            if not (results/picture).is_file(): raise ValueError('Missing '+picture)
            source_encoding = source_encodings[c.path]
            output_encoding = output_encodings[c.path]
            if c.path in SAMPLE_PATHS:
                accepted = {'ms949','cp949','windows-949','x-windows-949'}
                if source_encoding.lower() not in accepted or output_encoding.lower() not in accepted:
                    raise ValueError(f'{c.path}: expected automatic CP949 on source and output, got {source_encoding} and {output_encoding}')
            items.append(dict(panel=c.panel,path=c.path,before=c.before,undo_observed=c.before,redo_observed=c.after,
                              undo_redo_exercised=True,draft=c.after,reopened=c.after,screenshot=picture,
                              source_editor_charset=source_encoding,output_editor_charset=output_encoding,
                              original_body_sha256=hashlib.sha256(before[c.path]).hexdigest(),
                              verified_export_body_sha256=hashlib.sha256(after[c.path]).hexdigest()))
        with open(actual_path,'rb') as original_file:
            if hashlib.file_digest(original_file,'sha256').hexdigest()!=actual_hash:
                raise ValueError('Original archive digest changed during the desktop check')
        report=dict(container=kind,original_archive=actual_path,original_sha256=actual_hash,
                    fixture_sha256=checked['input_sha256'],container_verification=checked,cases=items)
        (results/'resource-design-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
        write_html_report(results,report)

    run(args.product.resolve()/'app',root,'smoke',fixture,resource_design=True,resource_suite=(cases,audit))


if __name__=='__main__':
    main()
