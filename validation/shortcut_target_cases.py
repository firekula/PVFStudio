"""Use Windows Shell32 itself to construct/read a local filesystem PIDL and verify a real DOF86 shortcut."""
import argparse
import ctypes
from datetime import datetime,timezone,timedelta
from hashlib import sha256
import json
from pathlib import Path
import struct
from static_attachment_cases import LNK, Case, Archive, verify, run

ROOT=Path(__file__).resolve().parents[1]
TARGET=r'E:\PVFStudio\动作\验证目标.dat'
ORIGINAL=r'D:\PVF修改工具\pvf\equipment\character\fighter\weapon'
EPOCH=datetime(1601,1,1,tzinfo=timezone.utc)
TIMES=['2024-03-15T04:05:06Z','2025-05-16T07:08:10Z','2026-07-17T09:10:12Z']

def pidl(path):
    shell=ctypes.WinDLL('shell32')
    shell.SHSimpleIDListFromPath.argtypes=[ctypes.c_wchar_p]
    shell.SHSimpleIDListFromPath.restype=ctypes.c_void_p
    shell.ILGetSize.argtypes=[ctypes.c_void_p]
    shell.ILFree.argtypes=[ctypes.c_void_p]
    pointer=shell.SHSimpleIDListFromPath(path)
    if not pointer:raise ValueError('SHSimpleIDListFromPath rejected '+path)
    try:return bytearray(ctypes.string_at(pointer,shell.ILGetSize(pointer)))
    finally:shell.ILFree(pointer)

def windows_path(ids):
    shell=ctypes.WinDLL('shell32')
    buf=ctypes.create_string_buffer(bytes(ids));path=ctypes.create_unicode_buffer(32768)
    assert shell.SHGetPathFromIDListW(buf,path)
    return path.value

def iso_ticks(ticks):
    seconds,fraction=divmod(ticks,10_000_000)
    t=EPOCH+timedelta(seconds=seconds)
    frac=f'{fraction*100:09}' if fraction else ''
    while frac.endswith('000'):frac=frac[:-3]
    return t.strftime('%Y-%m-%dT%H:%M:%S')+('.'+frac if frac else '')+'Z'

def material(source):
    n=struct.unpack_from('<H',source,76)[0];assert windows_path(source[78:78+n])==ORIGINAL
    cases=[Case('shortcut',LNK,'@目标路径',2,ORIGINAL,TARGET),
           Case('shortcut',LNK,'@文件属性',2,'0x00000010','0x00000021'),
           Case('shortcut',LNK,'@文件字节',2,'0','321')]
    original_flags=struct.unpack_from('<I',source,20)[0];assert original_flags==0x80083
    hdr=bytearray(source[:76]);struct.pack_into('<I',hdr,24,0x21);struct.pack_into('<I',hdr,52,321)
    # Windows supplies the root namespace, local drive and native Unicode file items.
    ids=pidl(TARGET);at=0
    while at<len(ids)-2:
        leaf=at;at+=struct.unpack_from('<H',ids,at)[0]
    assert at==len(ids)-2 and windows_path(ids)==TARGET
    ext=leaf+struct.unpack_from('<H',ids,at-2)[0]
    assert struct.unpack_from('<I',ids,ext+4)[0]==0xbeef0004
    struct.pack_into('<I',ids,leaf+4,321);struct.pack_into('<H',ids,leaf+12,0x21)
    for i,label in enumerate(('创建时间 UTC','访问时间 UTC','修改时间 UTC')):
        at=28+8*i;old=struct.unpack_from('<Q',source,at)[0];value=TIMES[i]
        cases.append(Case('shortcut',LNK,'@'+label,2,iso_ticks(old),value))
        t=datetime.fromisoformat(value);ticks=int((t-EPOCH).total_seconds())*10_000_000
        struct.pack_into('<Q',hdr,at,ticks)
        date=(t.year-1980)<<9|t.month<<5|t.day;time=t.hour<<11|t.minute<<5|t.second//2
        struct.pack_into('<HH',ids,[ext+8,ext+12,leaf+8][i],date,time)
    volume=struct.pack('<4I',17,0,0,16)+b'\0'
    ansi=TARGET.encode('gbk')+b'\0';wide=TARGET.encode('utf-16le')+b'\0\0'
    base=36+len(volume);suffix=base+len(ansi);unicode=suffix+1;usuffix=unicode+len(wide)
    info=struct.pack('<9I',usuffix+2,36,1,36,base,0,suffix,unicode,usuffix)+volume+ansi+b'\0'+wide+b'\0\0'
    expected=bytes(hdr)+struct.pack('<H',len(ids))+ids+info+bytes(4)
    return cases,expected

def confirm(original,changed):
    n=struct.unpack_from('<H',changed,76)[0];path=windows_path(changed[78:78+n])
    assert path==TARGET
    info=78+n;size=struct.unpack_from('<I',changed,info)[0]
    base,suffix,wide,wsuffix=[struct.unpack_from('<I',changed,info+pos)[0] for pos in (16,24,28,32)]
    assert changed[info+base:info+suffix-1].decode('gbk')==path
    assert changed[info+wide:info+wsuffix-2].decode('utf-16le')==path
    assert changed[info+size:]==bytes(4) and struct.unpack_from('<I',changed,20)[0]&8==0
    assert ORIGINAL.encode('gbk') in original and ORIGINAL.encode('utf-16le') in original
    assert ORIGINAL.encode('gbk') not in changed and ORIGINAL.encode('utf-16le') not in changed
    return dict(windows_SHGetPathFromIDListW=path,link_info_ansi=path,link_info_unicode=path,
                relative_path_present=False,tracker_present=False,old_property_cache_present=False)

def execute(root,product,attempt):
    source=root/'original-entries.pvf';archive=Archive.read(source)
    orig=archive.plaintext(next(e for e in archive.entries if e.path==LNK))
    cases,expected=material(orig)
    native=confirm(orig,expected)
    jar=product/'app/lib/pvf-studio.jar';digest=sha256(jar.read_bytes()).hexdigest()
    def write(_,file):
        with file.open('x',encoding='utf8',newline='\n') as f:
            for c in cases:print(c.panel,c.path,c.row,c.col,c.before,c.after,c.view,sep='\t',file=f)
        return 9
    def audit(_,out):
        edited=Archive.read(out/'edited.pvf')
        checked=verify(archive,edited,{LNK:expected})
        actual=edited.plaintext(next(e for e in edited.entries if e.path==LNK))
        assert confirm(orig,actual)==native
        records=(out/'resource-design-reopened.tsv').read_text(encoding='utf8').splitlines()
        history=(out/'resource-design-history.tsv').read_text(encoding='utf8').splitlines()
        for i,c in enumerate(cases):
            assert records[i].split('\t')==[c.panel,c.path,c.before,c.after,c.after]
            assert history[i].split('\t')==[c.panel,c.path,c.before,c.after]
            assert (out/f'reopened-panels/{i+1:02d}-shortcut.png').is_file()
        assert digest==sha256(jar.read_bytes()).hexdigest()
        provenance=json.loads((root/'sources.json').read_text(encoding='utf8'))[LNK]
        report=dict(checked,product_jar_sha256=digest,source_sha256=provenance['archive_sha256'],original_archive=provenance['archive'],
                    independent_windows_shell=native,native_payload_sha256=sha256(actual).hexdigest(),
                    cases=[dict(panel=c.panel,path=c.path,field=c.row[1:],before=c.before,after=c.after,draft=c.after,reopened=c.after,
                                undo_redo_exercised=True) for c in cases])
        (out/'shortcut-target-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    run(product/'app',root/attempt,'smoke',source,resource_design=True,resource_suite=(write,audit))

if __name__=='__main__':
    ap=argparse.ArgumentParser(description=__doc__);ap.add_argument('--output',type=Path,required=True)
    ap.add_argument('--product',type=Path,required=True);ap.add_argument('--attempt',required=True)
    args=ap.parse_args();root=args.output.resolve()
    if not root.is_relative_to(ROOT/'build') or Path(args.attempt).name!=args.attempt:ap.error('Use this worktree build/ and a new attempt')
    execute(root,args.product.resolve(),args.attempt)
