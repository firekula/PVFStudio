"""Edit an undecodable original Big5 string-table slot with a real B0 consumer, using the desktop byte column."""
import argparse
import hashlib
import json
import struct
from pathlib import Path
from original_panel_suite import ROOT,run,Case,write_tsv,write_html_report
from real_resource_panels import session_charsets
from replay_panel_acceptance import png
from verify_pvf import Archive,verify

SLOT=338879
OLD=bytes.fromhex('3F 93 56 8F A4 3F 3F 3F 8F D8')
NEW=OLD+b'!'
TABLE='stringtable.bin'
CONSUMER='cashshop/newarad_cashshop.shp'

def at(body,i):
    left,right=struct.unpack_from('<II',body,4+4*i)
    return body[4+left:4+right]

def independent(slot,old,new,body):
    count=struct.unpack_from('<I',body)[0]
    offsets=struct.unpack_from(f'<{count+1}I',body,4)
    assert 0<=slot<count and at(body,slot)==old
    delta=len(new)-len(old);left=offsets[slot]+4;right=offsets[slot+1]+4
    adjusted=list(offsets[:slot+1])+[v+delta for v in offsets[slot+1:]]
    prefix=struct.pack(f'<{count+2}I',count,*adjusted)
    expected=prefix+body[len(prefix):left]+new+body[right:]
    return count,expected

def main(fixture,product,output,expected_jar,prepare_only):
    manifest=json.loads((fixture/'source.json').read_text(encoding='utf-8'))
    assert manifest['sample']=='70S2'
    archive=Archive.read(fixture/'original-entries.pvf')
    assert hashlib.sha256(archive.data).hexdigest()==manifest['fixture_sha256']
    entries={e.path:e for e in archive.entries}
    table=archive.plaintext(entries[TABLE])
    assert hashlib.sha256(table).hexdigest()==manifest['payloads'][TABLE]
    try:OLD.decode('big5')
    except UnicodeDecodeError:pass
    else:raise ValueError('The original is decodable as Big5')
    count,expected=independent(SLOT,OLD,NEW,table)
    refs=[]
    for e in archive.entries:
        body=archive.plaintext(e)
        if not body.startswith(b'\xb0\xd0') or (len(body)-2)%5:continue
        refs.extend((e.path,i) for i,(tag,value) in enumerate(struct.iter_unpack('<Bi',body[2:])) if tag in (5,7) and value==SLOT)
    assert (CONSUMER,546) in refs
    dups=[i for i in range(count) if i!=SLOT and at(table,i)==OLD]
    case=Case('string-table',TABLE,SLOT%128,3,OLD.hex(' ').upper(),NEW.hex(' ').upper(),f'槽位 {SLOT}')
    print(f'{count} original slots; slot {SLOT}, row {case.row}, {len(OLD)} -> {len(NEW)} bytes; references={refs}; identical slots={dups}',flush=True)
    if prepare_only:return
    assert output and output.resolve().is_relative_to(ROOT/'build') and not output.exists()
    output=output.resolve();product=product.resolve()
    jar=product/'app/lib/pvf-studio.jar'
    jar_hash=hashlib.sha256(jar.read_bytes()).hexdigest()
    if expected_jar:assert jar_hash==expected_jar.lower()
    def cases(_,dest):
        write_tsv([case],dest);return 10
    def audit(src,res):
        changed=Archive.read(res/'edited.pvf')
        checked=verify(archive,changed,{TABLE:expected})
        actual=changed.plaintext(next(e for e in changed.entries if e.path==TABLE))
        assert struct.unpack_from('<I',actual)[0]==count
        for i in range(count):
            assert at(actual,i)==(NEW if i==SLOT else at(table,i)),f'Unexpected content at slot {i}'
        for file,index in refs:
            before=archive.plaintext(entries[file])
            after=changed.plaintext(next(e for e in changed.entries if e.path==file))
            assert after==before
            assert struct.unpack_from('<i',after,3+5*index)[0]==SLOT
        fail=res/'resource-design-failures.tsv'
        assert not fail.exists() or not fail.read_text(encoding='utf8').strip()
        h=[case.panel,case.path,case.before,case.after]
        assert (res/'resource-design-history.tsv').read_text(encoding='utf8').splitlines()==['\t'.join(h)]
        assert (res/'resource-design-reopened.tsv').read_text(encoding='utf8').splitlines()==['\t'.join(h+[case.after])]
        source_cs=session_charsets(res/'source-drafts')[TABLE]
        output_cs=session_charsets(res/'independent-output-drafts')[TABLE]
        assert source_cs.lower()==output_cs.lower()=='big5'
        picture='reopened-panels/01-string-table.png';png(res/picture)
        assert hashlib.sha256(jar.read_bytes()).hexdigest()==jar_hash
        item=dict(panel=case.panel,path=TABLE,view=case.view,field='原始字节（十六进制）',before=case.before,
                  undo_observed=case.before,redo_observed=case.after,undo_redo_exercised=True,
                  draft=case.after,reopened=case.after,screenshot=picture,source_editor_charset=source_cs,
                  output_editor_charset=output_cs,original_body_sha256=manifest['payloads'][TABLE],
                  verified_export_body_sha256=hashlib.sha256(actual).hexdigest())
        data=dict(container='UUID',original_archive=manifest['original_archive'],original_sha256=manifest['original_sha256'],
                  fixture_sha256=checked['input_sha256'],product_jar_sha256=jar_hash,container_verification=checked,
                  slot=SLOT,unchanged_slots=count-1,preserved_equal_slots=dups,unchanged_script_references=refs,
                  cases=[item],failed_cases=[])
        (res/'resource-design-verified.json').write_text(json.dumps(data,ensure_ascii=False,indent=2),encoding='utf8')
        write_html_report(res,data)
    run(product/'app',output,'smoke',archive.path,resource_design=True,resource_suite=(cases,audit))

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--fixture',type=Path,default=ROOT/'build/catalog-gui-variants')
    parser.add_argument('--product',type=Path,default=ROOT/'pvf-product/build/product/PVFStudio-0.15.27')
    parser.add_argument('--output',type=Path)
    parser.add_argument('--expect-jar-sha256')
    parser.add_argument('--prepare-only',action='store_true')
    args=parser.parse_args()
    main(args.fixture,args.product,args.output,args.expect_jar_sha256,args.prepare_only)
