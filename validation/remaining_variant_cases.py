"""Real damaged entries, checked donors and independent byte oracles for the repair panels."""
from __future__ import annotations
import argparse
import csv
from hashlib import sha256
import json
import re
from pathlib import Path
import struct
import subprocess
from argparse import Namespace

from resource_design_audit import archive_bytes
from verify_pvf import Archive, verify

ROOT = Path(__file__).resolve().parents[1]
ANI = 'equipment/character/swordman/avatar/neck/neck_x/tripleslash_bladespirit1.ani(copy)'
DIFF = 'passiveobject/new/light/1/animation/groop_01_appear_tail01.ani(diff)'
IMG = 'monster/newmonsters/gbl/webcannon/action/throwweb.img'
NUT = 'sqr/character/newswordman/hardattack_0/po_hardattack_0.nut'
STATS = 'equipment/oldequipmentstatinfolist.dat'
EMPTY = 'passiveobject/character/gunner/animation/g1/sdfsdfsdf'
SOURCE = 'local initialValue = 1;'
NUT_SOURCE={'DOF86':['sqr/character/atmage/tundrasoul/ap_atmage_tundrasoul.nut'],
            'Level100':['sqr/common.nut','sqr/character/thief/thief_header.nut']}
DONOR = 'throwweb.img'
PE_PATH='equipment/character/{}/equipmentaniadder.exe'
PE_PEER=PE_PATH.format('mage')
REQUESTS = {
    '70S2': (ANI, ANI[:-6], IMG, STATS, EMPTY),
    'DOF86': (IMG,),
    'Level100': (DIFF, DIFF[:-6], NUT)
}
ALIASES = {
    '70S2': [
        ['animation-layers','common/commoneffect/animation/avenger_aimpoint/3_wind_normal.ani.als__',''],
        ['ui','ui/blooddungeon/result800600.ui.bk',''],
        ['animation','character/priest/effect/animation/hammerofcontrition/hammer1.ani__','控件 animation-frame-fields'],
        ['quest','n_quest/alph(new)/marpissa1','']
    ],
    'Level100': [
        ['avatar','equipment/character/swordman/avatar/coat/1040015.equ(diff)',''],
        ['skill','skill/fighter/cangyu.skl(diff)',''],
        ['tile','map/216_fleet_fire/tile/battleship2_tile02.til(diff)','控件 tile-image-fields'],
        ['object','passiveobject/actionobject/monster/luke_raid/luke/summon_monster_26/bomb/bomb04.obj(diff)(diff)','']
    ]
}


def alias_run(root, product, sample, archive):
    import original_panel_suite as suite
    selection=root.with_name(root.name+'-requests.json')
    selection.write_text(json.dumps(ALIASES[sample],ensure_ascii=False), encoding='utf-8')
    args=Namespace(output=root,product=product,sample=sample,archive=archive,requests=selection,
                   only=None,start=0,limit=None)
    suite.prepare(args)
    suite.inspect(args)
    suite.select(args)
    pin_alias_fields(root)
    suite.exercise(args)


def pin_alias_fields(root):
    """Select native field ordinals independently of the post-export archive."""
    fields={
        'animation-layers':('[none effect add]',1,3,2,110,111),
        'ui':('[ui controls]',6,6,2,2,3),
        'animation':('[GRAPHIC EFFECT]',2,14,2,64,65),
        'quest':('[reward int data]',1,0,2,100,101),
        'avatar':('[grade]',0,0,2,2,3),
        'skill':('[purchase cost]',0,1,2,300,301),
        'tile':('[IMAGE]',1,1,1,2,3),
        'object':('[hp max]',0,5,2,35000,35001)
    }
    source=Archive.read(root/'original-entries.pvf')
    entries={e.path:e for e in source.entries}
    strings=source.plaintext(entries['stringtable.bin'])
    edits_file=root/'edits.json'
    edits=json.loads(edits_file.read_text(encoding='utf-8'))
    expected=json.loads((root/'source.json').read_text(encoding='utf-8'))['requests']
    if len(edits)!=len(expected):
        raise ValueError('Some requested variant panels have no editable field')
    for case in edits:
        tag,ordinal,row,col,before,after=fields[case['panel']]
        body=source.plaintext(entries[case['path']])
        for offset in range(2,len(body),5):
            code,value=struct.unpack_from('<Bi',body,offset)
            if code!=5:continue
            start,end=struct.unpack_from('<II',strings,4+4*value)
            if strings[4+start:4+end]!=tag.encode('ascii'):continue
            target=offset+5*(ordinal+1)
            if struct.unpack_from('<Bi',body,target)!=(2,before):raise ValueError((case['path'],tag,ordinal))
            case.update(row=row,col=col,field=f'{tag} [{ordinal}]',before=str(before),after=str(after),
                        patches=[(target+1,struct.pack('<i',before).hex(),struct.pack('<i',after).hex())])
            break
        else:raise ValueError((case['path'],tag))
    edits_file.write_text(json.dumps(edits,ensure_ascii=False,indent=2),encoding='utf-8')


def timeline(root, product, attempt):
    from resource_design_audit import Case
    from original_panel_suite import run as run_product, write_tsv
    source=root/'original-entries.pvf'
    original=Archive.read(source)
    entries={e.path:e for e in original.entries}
    path=next(p for kind,p,_ in ALIASES['70S2'] if kind=='animation')
    body=original.plaintext(entries[path])
    strings=original.plaintext(entries['stringtable.bin'])
    offsets={}
    for at in range(2,len(body),5):
        kind,slot=struct.unpack_from('<Bi',body,at)
        if kind!=5:continue
        lo,hi=struct.unpack_from('<II',strings,4+4*slot)
        name=strings[4+lo:4+hi]
        if name in (b'[FRAME MAX]',b'[FRAME019]'):
            if name in offsets:raise ValueError('Ambiguous frame section')
            offsets[name]=at
    count=offsets[b'[FRAME MAX]']+5
    if struct.unpack_from('<Bi',body,count)!=(2,20):raise ValueError('Expected twenty frames')
    expected=bytearray(body[:offsets[b'[FRAME019]']])
    struct.pack_into('<i',expected,count+1,19)
    target=Case('animation',path,2,2,'20','19','控件 animation-global-fields')
    def cases(_,file):
        write_tsv([target],file)
        return 8
    def audit(src,results):
        verified=verify(original,Archive.read(results/'edited.pvf'),{path:bytes(expected)})
        assert (results/'resource-design-history.tsv').read_text(encoding='utf-8').splitlines()==['\t'.join(('animation',path,'20','19'))]
        assert (results/'resource-design-reopened.tsv').read_text(encoding='utf-8').splitlines()==['\t'.join(('animation',path,'20','19','19'))]
        (results/'timeline-verified.json').write_text(json.dumps(verified,ensure_ascii=False,indent=2),encoding='utf-8')
    run_product(product/'app',root/attempt,'smoke',source,resource_design=True,resource_suite=(cases,audit))


def image_fields(root, product, attempt):
    import zlib
    from resource_design_audit import Case
    from original_panel_suite import run as run_product, write_tsv
    donor=(root/DONOR).read_bytes()
    metadata=json.loads((root/'source.json').read_text(encoding='utf-8'))
    if sha256(donor).hexdigest()!=metadata['archives']['DOF86']['entries'][IMG]:
        raise ValueError('Native IMG donor differs from original 86 source')
    actual=Archive.read(root/'original-entries.pvf')
    control=ANI[:-6]
    peer=next(e for e in actual.entries if e.path==control)
    fixture=root/(attempt+'.pvf')
    with fixture.open('xb') as f:f.write(archive_bytes({IMG:donor,control:actual.plaintext(peer)},True))
    rows=[Case('image',IMG,0,1,'BGRA8888','ARGB4444'),Case('image',IMG,0,2,'27 × 33','28 × 32'),
          Case('image',IMG,0,7,'原始','zlib')]
    def cases(_,out):
        write_tsv(rows,out)
        return 8
    def audit(src,results):
        output=Archive.read(results/'edited.pvf')
        edited=output.plaintext(next(e for e in output.entries if e.path==IMG))
        old=struct.unpack_from('<9i',donor,32)
        if old!=(16,5,27,33,3564,82,65,202,202):raise ValueError('Unexpected first native IMG frame')
        t,m,w,h,length,*box=struct.unpack_from('<9i',edited,32)
        if (t,m,w,h)!=(15,6,28,32) or box!=list(old[5:]):raise ValueError('Unexpected edited frame metadata')
        if edited[:32]!=donor[:32] or edited[68+length:]!=donor[68+old[4]:]:
            raise ValueError('An unrelated frame, reserved header or suffix changed')
        decoded=bytearray(w*h*2)
        for y in range(32):
            for x in range(27):
                b,g,r,a=donor[68+4*(27*y+x):72+4*(27*y+x)]
                pixel=(a>>4)<<12|(r>>4)<<8|(g>>4)<<4|b>>4
                struct.pack_into('<H',decoded,2*(w*y+x),pixel)
        stream=zlib.decompressobj()
        if stream.decompress(edited[68:68+length])+stream.flush()!=decoded or not stream.eof or stream.unused_data:
            raise ValueError('Converted, cropped, padded or compressed pixels differ')
        verified=verify(Archive.read(src),output,{IMG:edited})
        expected=['\t'.join(('image',IMG,c.before,c.after,c.after)) for c in rows]
        if (results/'resource-design-reopened.tsv').read_text(encoding='utf-8').splitlines()!=expected:
            raise ValueError('The desktop did not reopen all three image fields')
        verified['first_frame']={'original':old,'output':[t,m,w,h,length,*box],'pixel_sha256':sha256(decoded).hexdigest()}
        (results/'image-fields-verified.json').write_text(json.dumps(verified,ensure_ascii=False,indent=2),encoding='utf-8')
    run_product(product/'app',root/attempt,'smoke',fixture,resource_design=True,resource_suite=(cases,audit))


def prepare_nut(root,sources):
    if root.exists() or not root.is_relative_to(ROOT/'build'):raise ValueError('Use a fresh build directory')
    inv=inventory()
    parts={key:read_selected(src,NUT_SOURCE[key],inv[key]) for key,src in sources.items()}
    content=parts['DOF86']|parts['Level100']
    root.mkdir(parents=True)
    (root/'original-entries.pvf').write_bytes(archive_bytes(content,True))
    metadata={'archives':{key:dict(archive=str(src),sha256=inv[key],entries={p:sha256(b).hexdigest() for p,b in parts[key].items()})
                         for key,src in sources.items()},'requests':[['squirrel',p,''] for p in content]}
    (root/'source.json').write_text(json.dumps(metadata,ensure_ascii=False,indent=2),encoding='utf-8')


def nut_encoding(root,product,attempt):
    from resource_design_audit import Case
    from original_panel_suite import run as run_product, write_tsv
    from real_resource_panels import session_charsets
    source=root/'original-entries.pvf'
    original=Archive.read(source)
    bodies={e.path:original.plaintext(e) for e in original.entries}
    path='Character/ATMage/TundraSoul/ap_ATMage_TundraSoulCS.nut'
    rows=[Case('squirrel',NUT_SOURCE['DOF86'][0],0,2,path,path.replace('CS.nut','CS2.nut')),
          Case('squirrel',NUT_SOURCE['Level100'][0],0,2,'true','false'),
          Case('squirrel',NUT_SOURCE['Level100'][1],0,2,'251','252')]
    anchors=[rb'(?m)^\s*local isAppend = CNSquirrelAppendage\.sq_IsAppendAppendage\(target, "('+re.escape(path.encode())+rb')"',
             rb'(?m)^\s*return\s+(true);',rb'(?m)^SKILL_novaremnant\s*<-\s*(251)\b']
    expected={}
    for case,pattern in zip(rows,anchors):
        body=bodies[case.path];found=re.search(pattern,body)
        if not found or found.group(1)!=case.before.encode('ascii'):raise ValueError('Source field missing: '+case.path)
        a,b=found.span(1);expected[case.path]=body[:a]+case.after.encode('ascii')+body[b:]
    def cases(_,out):
        write_tsv(rows,out)
        return 8
    def audit(src,results):
        checked=verify(original,Archive.read(results/'edited.pvf'),expected)
        for workspace in ('source-drafts','independent-output-drafts'):
            enc=session_charsets(results/workspace)
            for row in rows:
                allowed=('iso-8859-1',) if row.path==NUT_SOURCE['Level100'][1] else ('x-windows-949','ms949','windows-949','cp949')
                if enc[row.path].lower() not in allowed:raise ValueError((workspace,row.path,enc[row.path]))
        checked['reopened_fields']=[dict(path=c.path,before=c.before,after=c.after) for c in rows]
        checked['source_charsets']=session_charsets(results/'source-drafts')
        checked['export_charsets']=session_charsets(results/'independent-output-drafts')
        (results/'nut-encoding-verified.json').write_text(json.dumps(checked,ensure_ascii=False,indent=2),encoding='utf-8')
    run_product(product/'app',root/attempt,'smoke',source,resource_design=True,resource_suite=(cases,audit))


def inventory():
    with (ROOT/'docs/resource-panel-coverage.tsv').open(encoding='utf-8') as f:
        return {r['sample']:r['sample_path_or_sha256'] for r in csv.DictReader(f,delimiter='\t') if r['record']=='archive'}


def read_selected(path, names, expected_digest):
    archive=Archive.read(path)
    if sha256(archive.data).hexdigest()!=expected_digest:
        raise ValueError(f'Original archive digest differs from inventory: {path}')
    found={e.path:archive.plaintext(e) for e in archive.entries if e.path in names}
    if set(found)!=set(names):
        raise ValueError(f'{path}: missing {set(names)-set(found)}')
    return found


def expected_changes(before, donor):
    if before[NUT]!=b'\xb0\xd0' or before[EMPTY] or not before[IMG].startswith(b'\xb0\xd0'):
        raise ValueError('Original payload differs from the supported repair case')
    if before[ANI]!=b'\x07' or b'\xef\xbf\xbd' not in before[DIFF]:
        raise ValueError('Expected truncated and transcoded ANI cases')
    if not donor.startswith(b'Neople Img File') and not donor.startswith(b'Neople Image Fil'):
        raise ValueError('The independently read IMG donor has no native image header')
    stats=bytearray(before[STATS])
    if len(stats)!=2+18432*34*5 or struct.unpack_from('<Bi',stats,42)!=(2,11):
        raise ValueError('Equipment row 0 slot 8 mismatch')
    struct.pack_into('<i',stats,43,12)
    return {ANI:before[ANI[:-6]],DIFF:before[DIFF[:-6]],IMG:donor,NUT:SOURCE.encode('utf-8'),EMPTY:b'A',STATS:bytes(stats)}


def prepare_pe(root,sources):
    if root.exists() or not root.is_relative_to(ROOT/'build'):
        raise ValueError('Use a fresh evidence directory inside build/')
    baselines=inventory()
    damaged={'DOF86':PE_PATH.format('thief'),'Level100':PE_PATH.format('fighter')}
    selected={s:read_selected(path,[damaged[s],PE_PEER],baselines[s]) for s,path in sources.items()}
    if selected['DOF86'][PE_PEER]!=selected['Level100'][PE_PEER]:
        raise ValueError('The two independently sourced donors differ')
    before=selected['DOF86']|selected['Level100']
    peer=before[PE_PEER]
    if before[damaged['DOF86']]!=b'MZ?\x03' or len(before[damaged['Level100']])!=66546:
        raise ValueError('Original damaged tool payload differs')
    off=struct.unpack_from('<I',peer,60)[0]
    if peer[off:off+4]!=b'PE\0\0':raise ValueError('Expected static PE signature')
    machine=struct.unpack_from('<H',peer,off+4)[0]
    if sha256(peer).hexdigest()!='2ae023d4e01f8cd9361c050efe454f07d59451b9fdc7def0ea1ae748bd8d2611':
        raise ValueError('Original tool identity mismatch')
    root.mkdir(parents=True)
    (root/'original-entries.pvf').write_bytes(archive_bytes(before,True))
    with (root/'repair-cases.tsv').open('x',encoding='utf-8',newline='\n') as f:
        for p in damaged.values():print('executable-recovery',p,1,'保留当前载荷','使用同包原件','executable',2,f'0x{machine:04X}',0,sep='\t',file=f)
    meta=dict(kind='executable-recovery',archives={s:dict(source=str(path),sha256=baselines[s],
              entries={p:sha256(b).hexdigest() for p,b in selected[s].items()}) for s,path in sources.items()})
    (root/'source.json').write_text(json.dumps(meta,ensure_ascii=False,indent=2),encoding='utf-8')
    print('Prepared two damaged original tool paths and their identical same-package donors',flush=True)


def prepare(root, sources):
    if root.exists() or not root.is_relative_to(ROOT/'build'):
        raise ValueError('Use a fresh evidence directory under this worktree build/')
    baselines=inventory()
    selected={name:read_selected(sources[name],paths,baselines[name]) for name,paths in REQUESTS.items()}
    before=selected['70S2'] | selected['Level100']
    donor=selected['DOF86'][IMG]
    after=expected_changes(before,donor)
    cases=[]
    for path in (ANI,DIFF):
        frames=struct.unpack_from('<H',after[path])[0]
        cases.append(('animation-recovery',path,1,'保留当前载荷','使用同包原件','animation',0,'FRAME000',frames))
    cases.extend([
        ('image-recovery',IMG,1,'保留原始载荷',DONOR,'image',2,'27 × 33',11),
        ('squirrel-placeholder',NUT,1,'',SOURCE,'squirrel',2,'1',0),
        ('legacy-equipment-stats',STATS,8,'11','12','legacy-equipment-stats',8,'12',18432),
        ('empty',EMPTY,1,'','41','empty',1,'41',2)
    ])
    root.mkdir(parents=True)
    subset=root/'original-entries.pvf'
    subset.write_bytes(archive_bytes(before,True))
    (root/DONOR).write_bytes(donor)
    with (root/'repair-cases.tsv').open('x',encoding='utf-8',newline='\n') as f:
        for c in cases:
            print(*c,sep='\t',file=f)
    meta={'archives':{s:{'source':str(p),'sha256':baselines[s],
                          'entries':{n:sha256(b).hexdigest() for n,b in selected[s].items()}} for s,p in sources.items()},
          'expected':{p:sha256(b).hexdigest() for p,b in after.items()}}
    (root/'source.json').write_text(json.dumps(meta,ensure_ascii=False,indent=2),encoding='utf-8')
    print(f'{len(before)} original entries, {len(cases)} cases, {subset.stat().st_size} fixture bytes',flush=True)


def check(root,results):
    original=Archive.read(root/'original-entries.pvf')
    before={e.path:original.plaintext(e) for e in original.entries}
    meta=json.loads((root/'source.json').read_text(encoding='utf-8'))
    if meta.get('kind')=='executable-recovery':
        donor=before[PE_PEER]
        if any(sha256(donor).hexdigest()!=a['entries'][PE_PEER] for a in meta['archives'].values()):
            raise ValueError('Source PE donor changed')
        expected={p:donor for p in before if p!=PE_PEER}
    else:
        expected=expected_changes(before,(root/DONOR).read_bytes())
    report=verify(original,Archive.read(results/'edited.pvf'),expected)
    with (root/'repair-cases.tsv').open(encoding='utf-8') as f:
        cases=list(csv.reader(f,delimiter='\t'))
    with (results/'variant-reopened.tsv').open(encoding='utf-8') as f:
        observations=list(csv.reader(f,delimiter='\t'))
    wanted=[[stage,c[1],c[0],c[5],c[7]] for stage in ('draft','export') for c in cases]
    if observations!=wanted:
        raise ValueError('The desktop did not observe every expected draft and export field')
    for i,c in enumerate(cases,1):
        if not (results/f'{i}-{c[0]}.png').is_file():
            raise ValueError('Missing screenshot for '+c[1])
    report['cases']=[dict(path=c[1],before_panel=c[0],reopened_panel=c[5],before=c[3],undo=c[3],redo=c[4],
                          reopened=c[7],sha256=sha256(expected[c[1]]).hexdigest()) for c in cases]
    (results/'variant-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
    print('Verified',len(cases),'desktop repair/edit/reopen cases',flush=True)


def run(root,app,attempt,verify_results=check):
    if Path(attempt).name!=attempt:
        raise ValueError('Use a single directory name for the run')
    execution=root/attempt
    execution.mkdir()
    jar=app/'lib/pvf-studio.jar'
    program_sha=sha256(jar.read_bytes()).hexdigest()
    results=execution/'results'
    config=execution/'ide-config'
    if results.exists(): raise ValueError('Results exist; choose a new evidence directory')
    config.mkdir(exist_ok=True)
    cmd=[str(app/'jbr/bin/java.exe'),f'@{app / "bin/pvf-studio.vmoptions"}',
         f'-Xbootclasspath/a:{app / "lib/nio-fs.jar"}',f'-Dpvf.studio.home={app}',
         f'-Didea.config.path={config}',f'-Didea.system.path={execution/"ide-system"}',
         f'-Didea.log.path={execution/"ide-log"}',f'-Didea.plugins.path={execution/"ide-plugins"}',
         '-Didea.is.integration.test=true',f'-Dpvf.smoke.variantRepair={root/"repair-cases.tsv"}',
         '-cp',f'{app/"lib/platform-loader.jar"};{app/"lib/pvf-studio.jar"}',
         'studio.pvf.product.PvfStudioMain','--smoke',str(root/'original-entries.pvf'),str(results)]
    with (execution/'desktop.log').open('x',encoding='utf-8') as log:
        subprocess.run(cmd,stdout=log,stderr=subprocess.STDOUT,check=True,timeout=360)
    if 'PVF_STUDIO_VARIANT_REPAIR_SMOKE_OK' not in (execution/'desktop.log').read_text(encoding='utf-8',errors='replace').splitlines():
        raise ValueError('Desktop process omitted its success marker')
    verify_results(root,results)
    if sha256(jar.read_bytes()).hexdigest()!=program_sha:
        raise ValueError('Desktop program JAR changed during the run')
    (results/'program.json').write_text(json.dumps({'jar':str(jar),'sha256':program_sha},ensure_ascii=False,indent=2),encoding='utf-8')


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    sub=parser.add_subparsers(dest='action',required=True)
    make=sub.add_parser('prepare')
    for name in REQUESTS: make.add_argument('--'+name,required=True,type=Path)
    pe=sub.add_parser('prepare-pe')
    for name in ('DOF86','Level100'): pe.add_argument('--'+name,required=True,type=Path)
    nut=sub.add_parser('prepare-nut')
    for name in NUT_SOURCE:nut.add_argument('--'+name,required=True,type=Path)
    gui=sub.add_parser('run')
    frames=sub.add_parser('timeline')
    frames.add_argument('--product',required=True,type=Path)
    frames.add_argument('--attempt',default='frame-count')
    image=sub.add_parser('image-fields')
    image.add_argument('--product',required=True,type=Path)
    image.add_argument('--attempt',default='image-fields')
    language=sub.add_parser('nut-encoding')
    language.add_argument('--product',required=True,type=Path)
    language.add_argument('--attempt',default='nut-fields')
    aliases=sub.add_parser('aliases')
    aliases.add_argument('--sample',choices=tuple(ALIASES),required=True)
    aliases.add_argument('--archive',type=Path,required=True)
    aliases.add_argument('--product',type=Path,required=True)
    gui.add_argument('--attempt',default='desktop')
    gui.add_argument('--product',required=True,type=Path)
    for subcommand in (make,pe,nut,gui,aliases,frames,image,language): subcommand.add_argument('--output',required=True,type=Path)
    args=parser.parse_args()
    if args.action=='prepare':
        prepare(args.output.resolve(),{name:getattr(args,name).resolve() for name in REQUESTS})
    elif args.action=='prepare-pe':
        prepare_pe(args.output.resolve(),{name:getattr(args,name).resolve() for name in ('DOF86','Level100')})
    elif args.action=='prepare-nut':
        prepare_nut(args.output.resolve(),{name:getattr(args,name).resolve() for name in NUT_SOURCE})
    elif args.action=='aliases':
        alias_run(args.output.resolve(),args.product.resolve(),args.sample,args.archive.resolve())
    elif args.action=='timeline':
        timeline(args.output.resolve(),args.product.resolve(),args.attempt)
    elif args.action=='image-fields':
        image_fields(args.output.resolve(),args.product.resolve(),args.attempt)
    elif args.action=='nut-encoding':
        nut_encoding(args.output.resolve(),args.product.resolve(),args.attempt)
    else:
        run(args.output.resolve(),args.product.resolve()/'app',args.attempt)
