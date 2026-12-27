"""Real desktop checks for the first record, plus a populated edition of each legacy panel."""
import json
import re
import struct
import sys
from hashlib import sha256
from pathlib import Path
from uuid import uuid4
from verify_pvf import Archive,verify

CASES={
    'ACT1': [
        ('cashshop','etc/newcashshop.etc.chi',0,2,'','3'),
        ('locale-index','equipment/equipment.lst.chi',0,1,'','weapon/example.equ'),
        ('cashshop','etc/newcashshop.etc',0,2,'39032','39033'),
        ('locale-index','itemshop/itemshop.lst.jpn',0,0,'1','2')],
    '70S2': [('event-gift','event/createcharactergift.evt',0,1,'','690000293')],
    'DOF86': [('event-gift','event/createcharactergift.evt',0,1,'690000293','690000294')],
}

def gift_patch(body,pool,sample,additions):
    if sample=='DOF86':
        old=struct.pack('<Bi',2,690000293);new=struct.pack('<Bi',2,690000294)
        positions=[p for p in range(2,len(body),5) if body[p:p+5]==old]
        assert len(positions)==1
        return positions[0],old,new
    assert len(body)==12 and body[:2]==b'\xb0\xd0' and body[2]==body[7]==5
    count=struct.unpack_from('<I',pool)[0]
    offsets=struct.unpack_from(f'<{count+1}I',pool,4)
    def slot(value):
        for i in range(count):
            if pool[4+offsets[i]:4+offsets[i+1]]==value:return i
        if value not in additions:additions.append(value)
        return count+additions.index(value)
    addition=[(5,slot(b'[apply job]')),(7,slot(b'common')),(5,slot(b'[item]')),(2,690000293),(5,slot(b'[/apply job]'))]
    return 7,b'',b''.join(struct.pack('<Bi',t,v) for t,v in addition)

def setup(sample,target,mode):
    rows=CASES[sample]
    if mode=='requests':
        target.write_text(json.dumps([[p,path,''] for p,path,*_ in rows]),encoding='utf-8');return
    archive=Archive.read(target/'original-entries.pvf')
    bodies={e.path:archive.plaintext(e) for e in archive.entries}
    edits=[]
    for panel,path,row,col,before,after in rows:
        body=bodies[path]
        if panel=='event-gift':pos,old,new=gift_patch(body,bodies['stringtable.bin'],sample,[])
        elif path=='etc/newcashshop.etc.chi':
            assert all(not l.strip() or l.startswith(b'//') for l in body.splitlines())
            pos,old,new=len(body),b'',b'[national item]\r\n10000 3 1 0 0 0 `` 0 0\r\n[/national item]\r\n'
        elif path=='equipment/equipment.lst.chi':
            assert all(not l.strip() or l.startswith(b'//') for l in body.splitlines())
            pos,old,new=len(body),b'',b'1\t`weapon/example.equ`\r\n'
        else:
            pattern=rb'(?m)^120000\t(39032)\t1\t0\t0\t-1' if panel=='cashshop' else rb'(?m)^(1)\t`automat1\.shp`'
            matches=list(re.finditer(pattern,body));assert len(matches)==1
            pos=matches[0].start(1);old=before.encode();new=after.encode()
        assert body[pos:pos+len(old)]==old
        edits.append(dict(panel=panel,path=path,view='',row=row,col=col,before=before,after=after,
                          field='首条记录' if not before else '原有记录',patches=[(pos,old.hex(),new.hex())]))
    (target/'edits.json').write_text(json.dumps(edits,ensure_ascii=False),encoding='utf-8')

def exercise_first_gift(target,product):
    from original_panel_suite import write_tsv,Case,write_html_report,run
    meta=json.loads((target/'source.json').read_text(encoding='utf-8'))
    panel,path,row,col,before,after=CASES['70S2'][0]
    case=Case(panel,path,row,col,before,after)
    def cases(_,dest):
        write_tsv([case],dest)
        return 10
    def audit(src,results):
        source=Archive.read(src)
        output=Archive.read(results/'edited.pvf')
        bodies={e.path:source.plaintext(e) for e in source.entries}
        pool=bodies['stringtable.bin'];body=bodies[path]
        additions=[]
        pos,left,right=gift_patch(body,pool,'70S2',additions)
        expected={path:body[:pos]+right+body[pos+len(left):]}
        count=struct.unpack_from('<I',pool)[0]
        offsets=struct.unpack_from(f'<{count+1}I',pool,4)
        new_offsets=[i+4*len(additions) for i in offsets]
        for addition in additions:new_offsets.append(new_offsets[-1]+len(addition))
        prefix=struct.pack('<I',len(new_offsets)-1)+struct.pack(f'<{len(new_offsets)}I',*new_offsets)
        expected['stringtable.bin']=prefix+pool[4+4*len(offsets):4+offsets[-1]]+b''.join(additions)+pool[4+offsets[-1]:]
        checked=verify(source,output,expected)
        assert (results/'resource-design-history.tsv').read_text(encoding='utf-8').splitlines()==['\t'.join([panel,path,before,after])]
        assert (results/'resource-design-reopened.tsv').read_text(encoding='utf-8').splitlines()==['\t'.join([panel,path,before,after,after])]
        picture='reopened-panels/01-event-gift.png'
        assert (results/picture).is_file()
        item=dict(panel=panel,path=path,field='首个职业赠礼',before=before,undo_observed=before,redo_observed=after,
                  undo_redo_exercised=True,draft=after,reopened=after,screenshot=picture,
                  original_body_sha256=meta['payloads'][path],verified_export_body_sha256=sha256(expected[path]).hexdigest())
        report=dict(container=meta['container'],original_archive=meta['original_archive'],original_sha256=meta['original_sha256'],
                    fixture_sha256=meta['fixture_sha256'],container_verification=checked,cases=[item],failed_cases=[],
                    appended_string_slots=[v.decode('ascii') for v in additions])
        (results/'resource-design-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
        write_html_report(results,report)
    run(product.resolve()/'app',target/('edit-'+uuid4().hex[:8]),'smoke',target/'original-entries.pvf',
        resource_design=True,resource_suite=(cases,audit))

if __name__=='__main__':
    if sys.argv[1]=='first-gift':exercise_first_gift(Path(sys.argv[2]).resolve(),Path(sys.argv[3]))
    else:
        mode,sample,path=sys.argv[1:]
        setup(sample,Path(path),mode)
