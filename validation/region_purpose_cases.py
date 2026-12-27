"""Real control, town and button editor cases with independent original native field offsets."""
import argparse
import csv
from hashlib import sha256
import json
from pathlib import Path
import struct

from original_panel_suite import Case, run, write_tsv
from remaining_variant_cases import ROOT, inventory
from resource_design_audit import archive_bytes
from verify_pvf import Archive, verify

CB='ui/expertjob.cbt'
UI='ui/expertjob/enchanttoolforenchanter.ui'
TOWN='town/stormpass.twn'
PUB='town/hendonmyre.twn'
CHANNEL='ui/pvp/channel/channelbutton.cbt'
POPUP='ui/hotkey/confirmwindow.ui'
TAB='ui/titlebook/despairtab.ui'
RANDOM='ui/common/randomimagelist.ui'
NORMAL='ui/titlebook/normaltab.ui'
NOTICE='ui/event/eventfolderlistpopupwindow/eventnoticedatalist.ui'
NOTICE_UI='UI/Event/EventFolderListPopupWindow/eventnotice001.ui'
IMG='Interface/newstyle/windows/PvP_Channel_list.img'
SPECS={
    'DNFS1C2':[
        (Case('button-skin',CB,1,1,'31','32'),360),
        (Case('ui',UI,'@dnf.str 文字编号',2,'19003','19004'),713),
        (Case('town',TOWN,'@城镇名',2,'<14::name_18150>','<14::name_18151>'),1205),
        (Case('town',PUB,'@酒馆参数 1',2,'330','331'),1316)],
    '70S2':[
        (Case('button-skin',CHANNEL,4,1,'7','8'),('[highlight index]',7)),
        (Case('ui',POPUP,'@宽',2,'16','17'),('[size]',5)),
        (Case('ui',TAB,1,2,'','100'),'control'),
        (Case('ui',RANDOM,0,2,'',IMG),'image'),
        (Case('ui',NORMAL,1,2,'','100'),'control'),
        (Case('ui',NOTICE,'@内容界面路径',2,'',NOTICE_UI),'event')],
    'DOF86':[
        (Case('ui','ui/craneminigame/craneminigamewin.ui','@文字参数',2,'','100'),'inline-text'),
        (Case('town','town/kor_shonan_holy.twn','@所需等级',2,'84','85'),('[need level]',5))],
}


def table_strings(body):
    count=struct.unpack_from('<I',body)[0]
    offsets=struct.unpack_from(f'<{count+1}I',body,4)
    slots={}
    for i in range(count):
        raw=body[4+offsets[i]:4+offsets[i+1]]
        if raw.isascii():slots.setdefault(raw.decode('ascii'),i)
    return slots


def expected(spec, body, slots):
    c,rule=spec
    if isinstance(rule,int):
        old,new=c.before.encode('ascii'),c.after.encode('ascii')
        assert body[rule:rule+len(old)]==old
        return body[:rule]+new+body[rule+len(old):]
    if isinstance(rule,tuple):
        wanted,tag=rule
        tokens=list(struct.iter_unpack('<Bi',body[2:]))
        idx=next(i for i,v in enumerate(tokens) if v==(tag,slots[wanted]))
        assert tokens[idx+1]==(2,int(c.before))
        wire=bytearray(body);struct.pack_into('<i',wire,2+5*(idx+1)+1,int(c.after));return bytes(wire)
    if rule=='inline-text':
        tokens=list(struct.iter_unpack('<Bi',body[2:]))
        initial=[(5,slots['[ui controls]']),(7,slots['[text]']),(7,slots['2']),(7,slots['']),(2,9),(2,-1)]
        hits=[i for i in range(len(tokens)-len(initial)+1) if tokens[i:i+len(initial)]==initial]
        assert len(hits)==1
        wire=bytearray(body)
        struct.pack_into('<i',wire,2+5*(hits[0]+3)+1,slots[c.after])
        return bytes(wire)
    if rule=='control':
        start=(5,slots['[ui controls]']);end=(5,slots['[/ui controls]'])
        assert body in (b'',b'\xb0\xd0'+b''.join(struct.pack('<Bi',*t) for t in (start,end)))
        tokens=[start,(7,slots['[control]']),(7,slots[c.after]),(2,0),(2,0),(2,0),(2,2),(2,0),(2,0),end]
    elif rule=='event':
        assert body==b'\xb0\xd0'
        native=[(5,'[unit]'),(5,'[title]'),(7,''),(5,'[type]'),(7,'event'),(2,0),(5,'[isNew]'),(2,0),
                (5,'[isOpen]'),(2,1),(5,'[startControlIdx]'),(2,0),(5,'[content ui]'),(7,c.after),(5,'[/unit]')]
        tokens=[(kind,slots[val] if isinstance(val,str) else val) for kind,val in native]
    else:
        assert rule=='image' and body==b'\xb0\xd0'
        tokens=[(5,slots['[image]']),(5,slots['[img path]']),(7,slots[c.after]),(5,slots['[index]']),(2,0),(5,slots['[/image]'])]
    return b'\xb0\xd0'+b''.join(struct.pack('<Bi',*t) for t in tokens)


def event_pool(body,slots):
    if NOTICE_UI in slots:return body
    count=struct.unpack_from('<I',body)[0]
    bounds=struct.unpack_from(f'<{count+1}I',body,4)
    raw=NOTICE_UI.encode('ascii');end=4+bounds[-1]
    shifted=[p+4 for p in bounds]; shifted.append(shifted[-1]+len(raw))
    slots[NOTICE_UI]=count
    return struct.pack('<I',count+1)+struct.pack(f'<{len(shifted)}I',*shifted)+body[4+len(bounds)*4:end]+raw+body[end:]


def prepare(root,sample,archive):
    if root.exists() or not root.is_relative_to(ROOT/'build'):raise ValueError('Use a new worktree build directory')
    original=Archive.read(archive)
    digest=sha256(original.data).hexdigest()
    if digest!=inventory()[sample]:raise ValueError('Source archive digest mismatch')
    requested={c.path for c,_ in SPECS[sample]}
    if sample in ('70S2','DOF86'):requested.add('stringtable.bin')
    if sample=='70S2':requested.update({'ui/titlebook/eventtab.ui',NOTICE_UI.lower()})
    chosen=[e for e in original.entries if e.path in requested]
    if len(chosen)!=len(requested):raise ValueError('Original entries absent')
    content={e.path:original.plaintext(e) for e in chosen}
    slots=table_strings(content['stringtable.bin']) if 'stringtable.bin' in content else {}
    if sample=='70S2':event_pool(content['stringtable.bin'],slots)
    for spec in SPECS[sample]:expected(spec,content[spec[0].path],slots)
    root.mkdir(parents=True)
    (root/'original-entries.pvf').write_bytes(archive_bytes(content,True,{e.path:e.raw_path for e in chosen}))
    meta=dict(sample=sample,original_archive=str(archive.resolve()),original_sha256=digest,
              payloads={p:sha256(b).hexdigest() for p,b in content.items()})
    (root/'source.json').write_text(json.dumps(meta,ensure_ascii=False,indent=2),encoding='utf8')


def exercise(root,product,attempt,which):
    meta=json.loads((root/'source.json').read_text(encoding='utf8'))
    specs=[s for s in SPECS[meta['sample']] if which=='all' or (which=='regular' and s[1] not in ('control','image','event'))
           or (which=='seeds' and s[1] in ('control','image','event'))]
    if not specs:raise ValueError('Nothing selected')
    def cases(_,dest):
        write_tsv([c for c,_ in specs],dest)
        return 8
    def audit(path,results):
        original=Archive.read(path)
        data={e.path:original.plaintext(e) for e in original.entries}
        if {p:sha256(b).hexdigest() for p,b in data.items()}!=meta['payloads']:raise ValueError('Native originals changed')
        slots=table_strings(data['stringtable.bin']) if 'stringtable.bin' in data else {}
        pool=event_pool(data['stringtable.bin'],slots) if any(r=='event' for _,r in specs) else None
        changes={c.path:expected((c,r),data[c.path],slots) for c,r in specs}
        if pool is not None:changes['stringtable.bin']=pool
        verification=verify(original,Archive.read(results/'edited.pvf'),changes)
        wanted=[c for c,_ in specs]
        for n,target in [('resource-design-history.tsv',[[c.panel,c.path,c.before,c.after] for c in wanted]),
                         ('resource-design-reopened.tsv',[[c.panel,c.path,c.before,c.after,c.after] for c in wanted])]:
            with (results/n).open(encoding='utf8',newline='') as f:
                if list(csv.reader(f,delimiter='\t'))!=target:raise ValueError('Unexpected desktop results in '+n)
        report=dict(original_archive=meta['original_archive'],original_sha256=meta['original_sha256'],container_verification=verification)
        (results/'regional-design-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    run(product/'app',root/attempt,'smoke',root/'original-entries.pvf',resource_design=True,resource_suite=(cases,audit))


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('root',type=Path)
    s=p.add_subparsers(dest='command',required=True)
    create=s.add_parser('prepare');create.add_argument('sample',choices=SPECS);create.add_argument('pvf',type=Path)
    play=s.add_parser('exercise');play.add_argument('product',type=Path);play.add_argument('attempt');play.add_argument('which',choices=['all','regular','seeds'])
    a=p.parse_args()
    if a.command=='prepare':prepare(a.root.resolve(),a.sample,a.pvf)
    else:exercise(a.root.resolve(),a.product.resolve(),a.attempt,a.which)
