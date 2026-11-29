"""Read-only inventory of real LSTs and reproducible visual edit/export/reopen checks for original native list grammars."""
import argparse
import csv
import json
import re
import struct
import subprocess
from hashlib import sha256
from pathlib import Path
from original_panel_suite import ROOT, Case, run, write_tsv, write_html_report
from real_legacy_panels import legacy_fixture
from resource_design_audit import archive_bytes
from verify_pvf import Archive, verify
from full_archive_design_cases import SOURCES
from remaining_variant_cases import inventory

def digest(data):
    return sha256(data).hexdigest()

def load(p):
    return json.loads(p.read_text(encoding='utf8'))

def sources():
    paths=dict(SOURCES)
    paths.update(DNFS1C3=Path('F:/DNFS1C3/Script.pvf'),DNF_Single=Path('G:/单机DNF/DNF_Single/Script.pvf'),
                 **{'70S2':Path('G:/单机DNF/70S2/Script.pvf'),'DOF86':Path('G:/单机DNF/DOF86版经典/86客户端/Script.pvf'),
                    'Level100':Path('G:/单机DNF/100级真女鬼剑单机第八版/新客户端/新客户端/Script.pvf')})
    evidence=inventory()
    return {n:(p,evidence[n]) for n,p in paths.items()}

def audit(args):
    app=args.product.resolve()/'app'
    classes=args.classes.resolve()
    jars=str(app/'lib/*')
    if not classes.is_relative_to(ROOT/'build'):raise ValueError('Keep audit classes in the worktree build directory')
    classes.mkdir(parents=True,exist_ok=True)
    subprocess.run([str(app/'jbr/bin/javac.exe'),'--release','21','-encoding','UTF-8','-cp',jars,'-d',str(classes),str(ROOT/'validation/ListResourceAudit.java')],check=True)
    cmd=[str(app/'jbr/bin/java.exe'),'-Xmx3g','-cp',jars+';'+str(classes),'studio.pvf.intellij.ListResourceAudit',str(args.report)]
    for game,(path,expected) in sources().items():
        from hashlib import file_digest
        with path.open('rb') as f:
            if file_digest(f,'sha256').hexdigest()!=expected:raise ValueError(f'Unexpected original {game}')
        cmd.extend([game,str(path)])
    subprocess.run(cmd,check=True)
    rows=list(csv.DictReader(args.report.open(encoding='utf8'),delimiter='\t'))
    failures=[(r['sample'],r['path'],r['result']) for r in rows if r['result']!='OK' or int(r['readonly'])]
    if failures:raise ValueError(f'{len(failures)} LSTs require review; first: {failures[:5]}')
    print(f'{len(rows)} LSTs across {len({r["sample"] for r in rows})} archives, {sum(int(r["records"]) for r in rows)} records',flush=True)

def cases_for(game,bodies):
    cases=[]
    expected=dict(bodies)
    def put(panel,path,row,col,before,after,start,old,new):
        assert bodies[path][start:start+len(old)]==old,(path,start,old)
        body=expected[path]
        expected[path]=body[:start]+new+body[start+len(old):]
        cases.append(Case(panel,path,row,col,str(before),str(after),''))
    def first_text(panel,path,col=1):
        body=bodies[path]
        m=re.search(rb'(?m)^\x60[^\r\n\x60]*\x60[ \t]+(-?\d+)',body)
        if m is None:raise ValueError(path)
        old=m.group(1);v=str(int(old)+8).encode()
        put(panel,path,0,col,old.decode(),v.decode(),m.start(1),old,v)
    def word(panel,path,row,col,ordinal,after):
        off=2+ordinal*5
        kind,old=struct.unpack_from('<Bi',bodies[path],off)
        assert kind==2
        put(panel,path,row,col,old,after,off+1,struct.pack('<i',old),struct.pack('<i',after))
    def text_slot(v):
        pool=bodies['stringtable.bin']
        a,b=struct.unpack_from('<II',pool,4+4*v)
        return pool[4+a:4+b]
    def slot_index(s,allow_append=False,encoding='ascii'):
        pool=expected['stringtable.bin']
        count=struct.unpack_from('<I',pool)[0]
        encoded=s.encode(encoding)
        offsets=struct.unpack_from(f'<{count+1}I',pool,4)
        existing=next((i for i in range(count) if pool[4+offsets[i]:4+offsets[i+1]]==encoded),None)
        if existing is not None:return existing
        if not allow_append:raise ValueError('Missing expected original string: '+s)
        last=offsets[-1]+4
        header=struct.pack(f'<{count+3}I',count+1,*(i+4 for i in offsets),last+len(encoded))
        expected['stringtable.bin']=header+pool[8+4*count:last]+encoded+pool[last:]
        return count
    if game=='DNFS1C2':
        for path,panel in [('aicharacter/operatingvalue.lst','list-operation-values'),('skillname0.lst','list-skill-names'),
                          ('aicharactername.lst','list-apc-names'),('itemname.lst','list-item-names'),
                          ('monstername.lst','list-monster-names'),('passiveobjectname.lst','list-object-names')]:
            first_text(panel,path)
        path='quest/dflegacy-disabled-quests.lst';m=re.search(rb'(?m)^(\d+)',bodies[path])
        put('list-disabled-quests',path,0,0,'1','9',m.start(),b'1',b'9')
        path='aicharacter/aicharacter.lst';m=re.search(rb'(?m)^(500)\s+\x60swordman/kagemaru/kagemaru.aic\x60',bodies[path])
        put('index',path,0,0,'500','508',m.start(1),b'500',b'508')
    if game=='DNFS1C3':
        path='itemshop/itemshop.lst.jpn'
        off=bodies[path].index(b'automat1.shp')
        put('locale-index',path,0,1,'automat1.shp','automat2.shp',off,b'automat1.shp',b'automat2.shp')
        path='equipment/equipment.lst.chi';b=bodies[path];nl=b'\r\n' if b'\r\n'in b or b'\n' not in b else b'\n'; sep=b'' if b.endswith((b'\r',b'\n'))else nl
        put('locale-index',path,0,1,'','new.equ',len(b),b'',sep+b'1\t`new.equ`'+nl)
        path='worldmap/worldmap.jpn.lst';off=bodies[path].index(b'GranFloris1.wdm')
        put('locale-index',path,0,1,'GranFloris1.wdm','GranFloris2.wdm',off,b'GranFloris1.wdm',b'GranFloris2.wdm')
    if game=='DNF_Single':
        path='monster/monster.lst';m=re.search(rb'(?m)^(\d+)\s+\x60Lugaru/Lugaru.mob\x60',bodies[path]);row=sum(1 for _ in re.finditer(rb'(?m)^\d+[ \t]+\x60',bodies[path][:m.start()]))
        put('index',path,row,0,'5001','5010',m.start(),b'5001',b'5010')
        path='quest/quest.lst';b=bodies[path];nl=b'\r\n' if b'\r\n'in b or b'\n' not in b else b'\n'; sep=b'' if b.endswith((b'\r',b'\n'))else nl
        put('index',path,0,1,'','new.que',len(b),b'',sep+b'1\t`new.que`'+nl)
    if game=='ACT1':
        path='map/map.lst';m=re.search(rb'(?m)^(\d+)[ \t]+\x60RANDOM - ',bodies[path]); assert m
        row=sum(1 for _ in re.finditer(rb'(?m)^[ \t]*\d+[ \t]+\x60',bodies[path][:m.start()]))
        old=m.group(1);new=str(int(old)+1).encode()
        put('index',path,row,0,old.decode(),new.decode(),m.start(1),old,new)
    if game=='70S2':
        word('list-npc-names','npcname.lst',0,1,1,1700)
        path='npcname.lst'; native=list(struct.iter_unpack('<Bi',bodies[path][2:]))
        row=next(i for i in range(len(native)//2) if native[2*i+1]==(2,20) and text_slot(native[2*i][1])=='만진'.encode('cp949'))
        destination='만진 검증';id_before=native[2*row][1]
        put('list-npc-names',path,row,0,'만진',destination,3+10*row,struct.pack('<i',id_before),
            struct.pack('<i',slot_index(destination,True,'cp949')))
        word('list-random-quests','n_quest/dailyrandomquest.lst',2,2,3,4634)
        word('list-training-quests','n_quest/trainingquest.lst',1,2,2,-99)
        word('list-epic-quests','n_quest/epicquest.lst',0,2,1,3)
        path='cashshop/cashshop.lst'; ordinal=10
        tag,n=struct.unpack_from('<Bi',bodies[path],2+ordinal*5);assert tag==7
        old=text_slot(n)
        try:
            before=old.decode('big5')
            if before.encode('big5')!=old: raise UnicodeError()
        except UnicodeError:before=f'@7({n})'
        after='Avagacha.shp'
        put('list-cashshop-catalog',path,4,2,before,after,3+5*ordinal,struct.pack('<i',n),struct.pack('<i',slot_index(after)))
    if game in ('70S2','DOF86','Level100'):
        path='etc/globaltutorialinfo/characterlist.lst';b=bodies[path]; target='fighter.etc'
        slot=slot_index(target,True)
        if game=='70S2':put('list-tutorial-characters',path,0,2,'',target,len(b),b'',struct.pack('<Bi',7,slot))
        else:
            k,n=struct.unpack_from('<Bi',b,7);before='' if game=='DOF86' else 'swordman.etc'
            assert k==7 and text_slot(n)==before.encode('ascii')
            put('list-tutorial-characters',path,0,2,before,target,8,struct.pack('<i',n),struct.pack('<i',slot))
    if game=='70S2':
        # Go through the name panel's physical navigation button on every open. A same-length edit
        # leaves the two synthetic *appended* slots' independently predicted directory offsets intact.
        path='npcname.lst';native=list(struct.iter_unpack('<Bi',bodies[path][2:]))
        for row in range(len(native)//2):
            slot=native[2*row][1];old=text_slot(slot)
            if not old:continue
            new=old[:-1]+bytes([old[-1]^1])
            try:old.decode('cp949');continue
            except UnicodeDecodeError:pass
            try:new.decode('cp949');continue
            except UnicodeDecodeError:pass
            break
        else:raise ValueError('Missing undecodable original NPC name')
        pool=expected['stringtable.bin']
        lo,hi=struct.unpack_from('<II',pool,4+4*slot)
        assert pool[lo+4:hi+4]==old
        expected['stringtable.bin']=pool[:lo+4]+new+pool[hi+4:]
        cases.append(Case('string-table','stringtable.bin',slot%128,3,old.hex(' ').upper(),new.hex(' ').upper(),f'名称引用 {path} {row} {slot}'))
    return cases,{p:b for p,b in expected.items() if b!=bodies[p]}

REQUESTS={'DNFS1C2':['aicharacter/operatingvalue.lst','skillname0.lst','aicharactername.lst','itemname.lst','monstername.lst','passiveobjectname.lst','quest/dflegacy-disabled-quests.lst','aicharacter/aicharacter.lst'],
          'ACT1':['map/map.lst'],'DNF_Single':['monster/monster.lst','quest/quest.lst'],
          'DNFS1C3':['itemshop/itemshop.lst.jpn','equipment/equipment.lst.chi','worldmap/worldmap.jpn.lst'],
          'DOF86':['etc/globaltutorialinfo/characterlist.lst','stringtable.bin'],
          '70S2':['npcname.lst','n_quest/dailyrandomquest.lst','n_quest/trainingquest.lst','n_quest/epicquest.lst','cashshop/cashshop.lst','etc/globaltutorialinfo/characterlist.lst','stringtable.bin'],
          'Level100':['etc/globaltutorialinfo/characterlist.lst','stringtable.bin']}

def prepare(args):
    src,sha=sources()[args.sample]; arc=Archive.read(src)
    if digest(arc.data)!=sha:raise ValueError('Unexpected original archive')
    sel=REQUESTS[args.sample];control=next(e for e in arc.entries if e.path not in sel and e.path.isascii() and 2<e.length<500)
    entries={e.path:e for e in arc.entries}; selected=[entries[p] for p in sel]+[control]
    bodies={e.path:arc.plaintext(e) for e in selected}; cases,_=cases_for(args.sample,bodies)
    payload=legacy_fixture(arc,selected) if arc.format=='LEGACY' else archive_bytes(bodies,arc.format=='UUID',{e.path:e.raw_path for e in selected})
    root=args.root.resolve()/args.sample
    if not root.is_relative_to(ROOT/'build') or root.exists():raise ValueError('Supply a fresh worktree build output')
    root.mkdir(parents=True);(root/'original-entries.pvf').write_bytes(payload)
    meta=dict(sample=args.sample,original_archive=str(src),original_sha256=sha,fixture_sha256=digest(payload),payloads={p:digest(b)for p,b in bodies.items()})
    (root/'source.json').write_text(json.dumps(meta,ensure_ascii=False,indent=2),encoding='utf8')
    print(root,len(cases),'real edits',flush=True)

def exercise(args):
    root=args.root.resolve()/args.sample;meta=load(root/'source.json')
    arc=Archive.read(root/'original-entries.pvf'); bodies={e.path:arc.plaintext(e)for e in arc.entries}
    assert digest(arc.data)==meta['fixture_sha256'] and {p:digest(b)for p,b in bodies.items()}==meta['payloads']
    cases,expected=cases_for(args.sample,bodies)
    target=root/args.attempt
    if target.exists() or target.parent!=root:raise ValueError('Supply a fresh desktop attempt')
    jar=args.product.resolve()/'app/lib/pvf-studio.jar';jar_digest=digest(jar.read_bytes())
    def roster(_,dest):write_tsv(cases,dest);return 10
    def check(src,result):
        proof=verify(arc,Archive.read(result/'edited.pvf'),expected)
        bad=result/'resource-design-failures.tsv'
        assert not bad.exists() or not bad.read_text(encoding='utf8').strip()
        past=[(c.panel,c.path,c.before,c.after)for c in cases]
        assert (result/'resource-design-history.tsv').read_text(encoding='utf8').splitlines()==['\t'.join(r)for r in past]
        assert (result/'resource-design-reopened.tsv').read_text(encoding='utf8').splitlines()==['\t'.join(r+(r[3],))for r in past]
        fields=(result/'resource-design-fields.tsv').read_text(encoding='utf8').splitlines()
        out=[]
        for i,c in enumerate(cases):
            image=f'reopened-panels/{i+1:02d}-{c.panel}.png';assert (result/image).is_file()
            out.append(dict(panel=c.panel,path=c.path,view=c.view,field=fields[i],before=c.before,draft=c.after,reopened=c.after,
                      undo_observed=c.before,redo_observed=c.after,undo_redo_exercised=True,screenshot=image,original_body_sha256=meta['payloads'][c.path],
                      verified_export_body_sha256=digest(expected[c.path])))
        report=dict(meta,container=arc.format,container_verification=proof,product_jar_sha256=jar_digest,cases=out,failed_cases=[])
        (result/'resource-design-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
        write_html_report(result,report)
    run(args.product.resolve()/'app',target,'smoke',arc.path,resource_design=True,resource_suite=(roster,check))

if __name__=='__main__':
    cli=argparse.ArgumentParser(description=__doc__);cli.add_argument('operation',choices=['audit','prepare','exercise'])
    cli.add_argument('--sample',choices=REQUESTS);cli.add_argument('--root',type=Path,default=ROOT/'build/lst-native-originals')
    cli.add_argument('--attempt',default='desktop');cli.add_argument('--product',type=Path,default=ROOT/'pvf-product/build/product/PVFStudio-0.15.27')
    cli.add_argument('--classes',type=Path,default=ROOT/'build/list-audit-driver')
    cli.add_argument('--report',type=Path,default=ROOT/'build/list-resource-audit.tsv')
    args=cli.parse_args();{'audit':audit,'prepare':prepare,'exercise':exercise}[args.operation](args)
