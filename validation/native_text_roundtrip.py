"""Exercise the real multiline and empty-native editors and verify all changed native words and slots."""
import hashlib
import json
import os
from pathlib import Path
import struct
import sys
from original_panel_suite import ROOT,run
from verify_pvf import Archive,verify

def main(fixture,product,output):
    if output.exists() or not output.resolve().is_relative_to(ROOT/'build'):
        raise ValueError("Use a new directory within build/")
    meta=json.loads((fixture/'source.json').read_text(encoding='utf-8'))
    assert meta['sample']=='70S2'
    source=Archive.read(fixture/'original-entries.pvf')
    keys={e.path:e for e in source.entries}
    pool=source.plaintext(keys['stringtable.bin'])
    count=struct.unpack_from('<I',pool)[0]
    indexes=struct.unpack_from(f'<{count+1}I',pool,4)
    def slot(i):return pool[4+indexes[i]:4+indexes[i+1]]
    path='event/attendance.evt';body=source.plaintext(keys[path])
    p=next(i+5 for i in range(2,len(body),5) if body[i]==5 and slot(struct.unpack_from('<i',body,i+1)[0]).lower()==b'[explain]')
    assert body[p]==7
    original=slot(struct.unpack_from('<i',body,p+1)[0])
    after=b'X'+original
    assert b'\r\n' in original and after not in (slot(i) for i in range(count))
    assert source.plaintext(keys['dummy.etc'])==b'\xb0\xd0'
    new_offsets=[x+4 for x in indexes];new_offsets.append(new_offsets[-1]+len(after))
    new_pool=struct.pack('<I',count+1)+struct.pack(f'<{count+2}I',*new_offsets)
    new_pool+=pool[4+4*len(indexes):4+indexes[-1]]+after+pool[4+indexes[-1]:]
    expected={path:body[:p]+struct.pack('<Bi',7,count)+body[p+5:],'stringtable.bin':new_pool,
              'dummy.etc':b'\xb0\xd0'+struct.pack('<Bi',2,13)}
    jar=product.resolve()/'app/lib/pvf-studio.jar'
    program_hash=hashlib.sha256(jar.read_bytes()).hexdigest()
    original_opts=os.environ.get('JAVA_TOOL_OPTIONS')
    os.environ['JAVA_TOOL_OPTIONS']=(original_opts or '')+' -Dpvf.smoke.nativeText=true'
    try:run(product.resolve()/'app',output.resolve(),'smoke',source.path)
    finally:
        if original_opts is None:os.environ.pop('JAVA_TOOL_OPTIONS',None)
        else:os.environ['JAVA_TOOL_OPTIONS']=original_opts
    res=output/'smoke-results'
    assert 'PVF_STUDIO_NATIVE_TEXT_SMOKE_OK' in (output/'smoke.log').read_text(encoding='utf-8')
    checked=verify(source,Archive.read(res/'edited.pvf'),expected)
    assert (res/'original-field.txt').read_bytes()==original.decode('big5').encode('utf-8')
    assert (res/'reopened-field.txt').read_bytes()==after.decode('big5').encode('utf-8')
    for image in ['reopened-multiline.png','reopened-native-field.png']:assert (res/image).is_file()
    if hashlib.sha256(jar.read_bytes()).hexdigest()!=program_hash:raise ValueError('The product changed during this run')
    report=dict(product_jar_sha256=program_hash,original_archive=meta['original_archive'],original_sha256=meta['original_sha256'],
                changes={k:hashlib.sha256(v).hexdigest() for k,v in expected.items()},container_verification=checked,
                reopened_field='X'+original.decode('big5'),crlf_count=original.count(b'\r\n'),empty_script_value=13)
    (res/'native-text-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
    print(f"Verified {report['crlf_count']} native CRLF and original header-only script")

if __name__=='__main__':main(*(Path(x) for x in sys.argv[1:]))
