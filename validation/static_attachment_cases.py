"""Exercise real RAR4 member editing/import, Unicode Shell Link additions and unsigned PE metadata."""
import argparse
from hashlib import sha256
import json
import os
from pathlib import Path
import struct
import subprocess
import sys
import zlib
from resource_design_audit import archive_bytes, Case
from remaining_variant_cases import read_selected, inventory
from verify_pvf import Archive, verify

ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'tools'))
from check_product import run

RAR86='passiveobject/actionobject/monster/anton_awakening/phase3/medel/bottom/bottom.rar'
RAR100='stackable/professional/bead/mj/mj.rar'
LNK='character/weapon.lnk'
PE='passiveobject/character/fighter/animation/resizer.exe'
SOURCE={'DOF86':(LNK,RAR86),'Level100':(RAR100,),'DNFS1C2':(PE,)}

def prepare(out,previous):
    out.mkdir(parents=True)
    payloads={}
    sources={}
    for edition,paths in SOURCE.items():
        root=previous/edition
        meta=json.loads((root/'source.json').read_text(encoding='utf8'))
        donor=Path(meta['original_archive'])
        assert meta['original_sha256']==inventory()[edition]
        subset=Archive.read(root/'original-entries.pvf')
        assert sha256(subset.data).hexdigest()==meta['fixture_sha256']
        for path in paths:
            if path in meta['payloads']:
                content=subset.plaintext(next(e for e in subset.entries if e.path==path))
                assert sha256(content).hexdigest()==meta['payloads'][path]
            else:
                content=read_selected(donor,{path},meta['original_sha256'])[path]
            payloads[path]=content
            sources[path]=dict(edition=edition,archive=str(donor),archive_sha256=meta['original_sha256'],body_sha256=sha256(content).hexdigest())
    fixture=out/'original-entries.pvf'
    fixture.write_bytes(archive_bytes(payloads,True))
    (out/'sources.json').write_text(json.dumps(sources,ensure_ascii=False,indent=2),encoding='utf8')
    # Actual tar reader independent of the Java header writer.
    for name,path in [('bottom',RAR86),('mj',RAR100)]:
        file=out/(name+'.rar');file.write_bytes(payloads[path])
        tar=Path(os.environ['SystemRoot'])/'System32/tar.exe'
        listing=subprocess.check_output([tar,'-tf',file]).splitlines()
        member=listing[0].decode('ascii')
        content=subprocess.check_output([tar,'-xOf',file,'--',member])
        (out/(name+'.member')).write_bytes(content)
        print(name,len(listing),'members, first:',member,len(content))
    audit_members(out)

def audit_members(root):
    from collections import Counter
    rows=[]
    for file in [root/'bottom.rar',root/'mj.rar']:
        raw=file.read_bytes();cursor=0;at=7;entries=[]
        all_bytes=subprocess.check_output([Path(os.environ['SystemRoot'])/'System32/tar.exe','-xOf',file])
        while at+7<=len(raw):
            kind,flags,n=struct.unpack_from('<BHH',raw,at+2)
            assert (zlib.crc32(raw[at+2:at+n])&65535)==struct.unpack_from('<H',raw,at)[0]
            size=struct.unpack_from('<I',raw,at+7)[0] if flags&0x8000 else 0
            if kind==0x74:
                length=struct.unpack_from('<I',raw,at+11)[0];crc=struct.unpack_from('<I',raw,at+16)[0]
                names=struct.unpack_from('<H',raw,at+26)[0];name=raw[at+32:at+32+names].decode('ascii')
                payload=all_bytes[cursor:cursor+length];cursor+=length
                assert len(payload)==length and zlib.crc32(payload)==crc,(file,name)
                content='directory' if (flags&0xe0)==0xe0 else 'PVF text script' if payload.lstrip().startswith(b'#PVF_File') else 'binary'
                entries.append(dict(name=name,compressed=size,uncompressed=length,method=hex(raw[at+25]),crc32=f'{crc:08X}',payload=content))
            at+=n+size
            if kind==0x7b:break
        assert at==len(raw) and cursor==len(all_bytes)
        rows.append(dict(source=file.name,sha256=sha256(raw).hexdigest(),entry_count=len(entries),uncompressed_bytes=cursor,
                         compressed_bytes=sum(e['compressed'] for e in entries),by_format=dict(Counter(e['payload'] for e in entries)),
                         by_extension=dict(Counter(Path(e['name']).suffix or 'directory' for e in entries)),
                         method_counts=dict(Counter(e['method'] for e in entries)),all_crc32_checked=True,entries=entries))
    (root/'original-members-audit.json').write_text(json.dumps(rows,ensure_ascii=False,indent=2),encoding='utf8')

def rar_edit(original,replacement):
    main=7
    header=main+struct.unpack_from('<H',original,main+5)[0]
    assert original[header+2]==0x74 and struct.unpack_from('<H',original,header+3)[0]==0x9020
    size=struct.unpack_from('<H',original,header+5)[0]
    packed=struct.unpack_from('<I',original,header+7)[0]
    h=bytearray(original[header:header+size])
    struct.pack_into('<II',h,7,len(replacement),len(replacement))
    struct.pack_into('<I',h,16,zlib.crc32(replacement))
    h[25]=0x30
    struct.pack_into('<H',h,0,zlib.crc32(h[2:])&0xffff)
    return original[:header]+h+replacement+original[header+size+packed:]

def expand(root,product,attempt,verify_only=False,group='all'):
    dest=root/attempt
    if dest.exists() and not verify_only:raise ValueError('Use a fresh evidence directory')
    archive=Archive.read(root/'original-entries.pvf')
    raw={e.path:archive.plaintext(e) for e in archive.entries}
    expected=dict(raw);cases=[]
    bot=(root/'bottom.member').read_bytes()
    assert bot.startswith(b'#PVF_File') and bot.isascii()
    mj=(root/'mj.member').read_bytes()
    for p,new,action in [(RAR86,bot+b' ','RAR 正文'),(RAR100,mj+b'\r\n','RAR 导入 replacement.stk')]:
        cases.append(Case('rar',p,'@成员内容',2,'保留原压缩内容',new.hex(),action))
        expected[p]=rar_edit(raw[p],new)
    link=bytearray(raw[LNK]);flags=struct.unpack_from('<I',link,20)[0]
    assert flags==0x80083
    pos=76+2+struct.unpack_from('<H',link,76)[0]
    pos+=struct.unpack_from('<I',link,pos)[0]
    link_cases=[(0,'说明','PVF 工具'),(1,'相对路径','..\\equipment\\weapon'),(2,'工作目录','D:\\PVF\\测试'),(3,'参数','--preview'),(4,'图标位置','icons\\weapon.ico')]
    strings=b''
    for i,label,value in link_cases:
        cases.append(Case('shortcut',LNK,'@'+label,2,'',value))
        data=value.encode('utf-16le');strings+=struct.pack('<H',len(data)//2)+data
        flags|=4<<i
    struct.pack_into('<I',link,20,flags)
    for label,at,fmt,new in [('显示命令',60,'I',3),('热键',64,'H',577)]:
        old=struct.unpack_from('<'+fmt,link,at)[0];assert new!=old
        cases.append(Case('shortcut',LNK,'@'+label,2,str(old),str(new)))
        struct.pack_into('<'+fmt,link,at,new)
    expected[LNK]=link[:pos]+strings+link[pos:]
    pe=bytearray(raw[PE]);p=struct.unpack_from('<I',pe,60)[0];opt=p+24
    assert struct.unpack_from('<I',pe,opt+64)[0]==0
    pos=opt+struct.unpack_from('<H',pe,p+20)[0]
    name=pe[pos:pos+8].split(b'\0')[0].decode('ascii')
    cases.append(Case('executable',PE,'@节名称',2,name,'.qa'))
    pe[pos:pos+8]=b'.qa'+bytes(5)
    for label,at,fmt in [('COFF 时间戳',p+8,'I'),('操作系统主版本',opt+40,'H'),('子系统次版本',opt+50,'H')]:
        v=struct.unpack_from('<'+fmt,pe,at)[0]
        cases.append(Case('executable',PE,'@'+label,2,str(v),str(v+1)))
        struct.pack_into('<'+fmt,pe,at,v+1)
    expected[PE]=bytes(pe)
    if group!='all':
        cases=[c for c in cases if (c.path==RAR100)==(group=='import')]
    edited={c.path for c in cases}
    expected={p:bytes(b) for p,b in expected.items() if p in edited}
    jar=product/'app/lib/pvf-studio.jar'
    digest=sha256(jar.read_bytes()).hexdigest()
    if verify_only:
        stamp=json.loads((dest/'smoke-results/program.json').read_text(encoding='utf8'))
        if digest!=stamp['sha256'].lower():raise ValueError('Supplied desktop program differs from the recorded run')
    def suite(_,file):
        (file.parent/'replacement.stk').write_bytes(mj+b'\r\n')
        with file.open('x',encoding='utf8',newline='\n') as f:
            for c in cases:print(c.panel,c.path,c.row,c.col,c.before,c.after,c.view,sep='\t',file=f)
        return 9
    def audit(_,results):
        checked=verify(archive,Archive.read(results/'edited.pvf'),expected)
        seen=(results/'resource-design-reopened.tsv').read_text(encoding='utf8').splitlines()
        history=(results/'resource-design-history.tsv').read_text(encoding='utf8').splitlines()
        for i,c in enumerate(cases):
            assert seen[i].split('\t')==[c.panel,c.path,c.before,c.after,c.after]
            assert history[i].split('\t')==[c.panel,c.path,c.before,c.after]
            assert (results/f'reopened-panels/{i+1:02d}-{c.panel}.png').is_file()
        assert digest==sha256(jar.read_bytes()).hexdigest()
        provenance=json.loads((root/'sources.json').read_text(encoding='utf8'))
        editions={}
        for path,source in provenance.items():
            edition=editions.setdefault(source['edition'],dict(source=source['archive'],sha256=source['archive_sha256'],entries={}))
            edition['entries'][path]=source['body_sha256']
        report=dict(checked,product_jar_sha256=digest,sources=editions,
                    cases=[dict(panel=c.panel,path=c.path,field=str(c.row).lstrip('@'),view=c.view,before=c.before,after=c.after,
                                reopened=c.after,draft=c.after,undo_redo_exercised=True,
                                verified_export_body_sha256=sha256(expected[c.path]).hexdigest()) for c in cases])
        (results/'static-attachments-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    if verify_only:audit(archive,dest/'smoke-results')
    else:run(product/'app',dest,'smoke',root/'original-entries.pvf',resource_design=True,resource_suite=(suite,audit))

if __name__=='__main__':
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument('action',choices=['prepare','run','verify'])
    ap.add_argument('--output',type=Path,required=True);ap.add_argument('--previous',type=Path);ap.add_argument('--product',type=Path);ap.add_argument('--attempt',default='desktop')
    ap.add_argument('--group',choices=['all','properties','import'],default='all')
    args=ap.parse_args();out=args.output.resolve()
    if not out.is_relative_to(ROOT/'build') or Path(args.attempt).name!=args.attempt:ap.error('Use this worktree build directory')
    if args.action=='prepare':prepare(out,args.previous.resolve())
    elif args.group=='all':
        for group in ('properties','import'):
            expand(out,args.product.resolve(),args.attempt+'-'+group,args.action=='verify',group)
    else:expand(out,args.product.resolve(),args.attempt,args.action=='verify',args.group)
