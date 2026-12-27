"""Original resource choices for the purpose-specific tables, events, shops and client rules."""
import argparse
import json
import struct
from pathlib import Path


SAMPLES = {
    'ACT1': {
        'experience': 'character/exptable.tbl',
        'price': 'character/pvppricetable.tbl',
        'constants': 'data/extern.sd',
        'quest-remap': 'quest/questmappingtable.tbl',
        'dungeon-balance': 'monster/monsterapcdifficultybonus.tbl',
    },
    '70S2': {
        'attendance': 'event/attendance.evt',
        'event-growth': 'event/growthcapsule.evt',
        'event-exchange': 'event/2012newyearevent.evt',
        'event-mission': 'event/conditionevent.evt',
        'event-calendar': 'event/ingameeventlist.evt',
        'event-game': 'event/bingoevent.evt',
        'event-room': 'event/eventetc.evt',
        'event-spawn': 'event/ridableevent.evt',
        'event-server': 'event/eventserver/eventserverlevelreward.evt',
        'job-gifts': 'event/eventreward/reward.evt',
        'event-avatar': 'event/eventavatarlist.evt',
        'marble-cell': 'event/bluemarble/tile/boss_unique.bt',
        'marble-board': 'event/bluemarble/map/1.bm',
        'shop-counters': 'cashshop/sudden_shop_1.shp',
        'avatar-pool': 'cashshop/cap_avagacha.shp',
        'shop-bonus': 'cashshop/purcahsebonusitem.shp',
        'key-bindings': 'clientonly/hotkeysystem.co',
        'client-skills': 'clientonly/skillshoptextguide.co',
        'hud-menu': 'clientonly/mainhudmenu.co',
        'client-triggers': 'clientonly/eventmaker/growdialog.co',
        'client-commands': 'clientonly/gmcmdmap.co',
        'profession': 'character/expertjob.etc',
        'char-defaults': 'character/characteretc/atfighter.etc',
        'quest-tuning': 'n_quest/questparameter.etc',
        'tower-apc': 'aicharacter/towerofdespair_apc.etc',
        'world-pattern': 'worldmap/worldmappatterntable.tbl',
        'monster-stats': 'monster/bossmonsterbaseparameter.tbl',
        'dungeon-revision': 'dungeon/southerndale/table/southerndale.tbl',
        'raid-switch': 'dungeon/event/dual/table/dual_raid.tbl',
        'race': 'event/racingdungeon/racingdungeon.info',
        'favor': 'npc/common.dat',
    },
    'DOF86': {
        'collection': 'localization/collectbox/collectboxbuffinfo.etc',
        'localized-items': 'localization/avatarseteffect/avatarseteffect.etc',
    },
}


def requests(sample):
    return [['catalog-' + kind,path,''] for kind,path in SAMPLES[sample].items()]

EMPTY_MONSTER='monster/newmonsters/advanceatlar/enemy/bloodlugaru/table/advancealtarmonsterbaseparameter.tbl'
EXTRA = [
    ('attendance','event/attendance.evt','fatigue · 1',0,1,'30','31','fatigue',0),
    ('marble-cell','event/bluemarble/tile/boss_unique.bt','enter dungeon · 1',0,1,'1','2','enter dungeon',0),
    ('client-skills','clientonly/skillshoptextguide.co','color · 1',0,1,'230','231','color',0),
    ('client-triggers','clientonly/eventmaker/growdialog.co','levelup · 1',0,1,'18','19','levelup',0),
    ('placeholder','dummy.etc','',0,1,'','1','new-integer',0),
    ('monster-stats',EMPTY_MONSTER,'',0,1,'','1','new-monster',0),
    ('event-room','event/seriablessing.evt','',0,1,'','5','new-blessing',0),
    ('attendance','event/jobfatigue.evt','',0,1,'','5','new-fatigue',0),
    ('raid-switch','dungeon/event/dual/table/dual_raid.tbl','',0,3,'True','False','plain',0),
    ('shop-counters','cashshop/newarad_cashshop.shp','',0,6,'300','301','coin',5),
    ('constants','data/test.sd','',0,1,'','pvp deathmatch single play 50019','new-constant',0),
    ('char-defaults','character/characteretc/atfighter.etc','',0,1,'defaultEquipment','christmas2007','equipment index',0),
]


def extra_edits(output):
    from verify_pvf import Archive
    source=Archive.read(output/'original-entries.pvf')
    bodies={e.path:source.plaintext(e) for e in source.entries}
    table=bodies['stringtable.bin']
    count=struct.unpack_from('<I',table)[0]
    offsets=struct.unpack_from(f'<{count+1}I',table,4)
    def slot(i):
        return table[4+offsets[i]:4+offsets[i+1]]
    def find_slot(name):
        raw=name.encode('ascii')
        return next(i for i in range(count) if slot(i)==raw)
    def word(kind,n):
        return struct.pack('<Bi',kind,n)
    edits=[]
    for kind,path,view,row,col,old,new,native,pos in EXTRA:
        body=bodies[path]
        if native=='plain':
            left=old.encode('ascii');right=new.encode('ascii')
            assert body.count(left)==1
            start=body.index(left)
        elif native.startswith('new-'):
            assert body.startswith(b'\xb0\xd0')
            start=2;left=b''
            if native=='new-constant':
                assert len(body)==2
                right=word(5,find_slot('[int]'))+word(7,find_slot(new))+word(2,0)+word(5,find_slot('[/int]'))
            else:
                width={'new-monster':24,'new-integer':1,'new-blessing':6,'new-fatigue':1}[native]
                if native in ('new-blessing','new-fatigue'):
                    assert len(body)==12 and body[2]==body[7]==5
                    start=7
                else:assert len(body)==2
                right=word(2,int(new))+word(2,0)*(width-1)
        else:
            assert body.startswith(b'\xb0\xd0')
            start=next(i for i in range(2,len(body),5) if body[i]==5 and
                       slot(struct.unpack_from('<i',body,i+1)[0]).lower()==('['+native+']').encode('ascii'))+5*(1+pos)
            if old.isdecimal():
                left=word(2,int(old));right=word(2,int(new))
            else:
                left=body[start:start+5];assert left[0]==7 and slot(struct.unpack_from('<i',left,1)[0])==old.encode('ascii')
                right=word(7,find_slot(new))
        assert body[start:start+len(left)]==left,(path,native)
        edits.append(dict(panel='catalog-'+kind,path=path,view=view,row=row,col=col,before=old,after=new,
                          field=native,patches=[(start,left.hex(),right.hex())]))
    (output/'edits.json').write_text(json.dumps(edits,ensure_ascii=False),encoding='utf-8')


if __name__ == '__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('sample',choices=[*SAMPLES,'70S2-variants','verify-variants'])
    parser.add_argument('output',type=Path)
    args=parser.parse_args()
    if args.sample=='verify-variants':extra_edits(args.output)
    else:
        rows=[['catalog-'+r[0],r[1],r[2]] for r in EXTRA] if args.sample=='70S2-variants' else requests(args.sample)
        args.output.write_text(json.dumps(rows,ensure_ascii=False,indent=2),encoding='utf-8')
