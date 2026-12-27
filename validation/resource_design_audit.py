"""Synthetic desktop panel fixtures and independent byte-level PVF round-trip checks."""
import argparse
from dataclasses import dataclass
import hashlib
import json
from pathlib import Path
import struct
import zlib

from test_verify_pvf import encrypt
from verify_pvf import Archive, verify
from resource_panel_report import prototype_names, write_html_report


@dataclass(frozen=True)
class Case:
    panel: str
    path: str
    row: int | str
    col: int
    before: str
    after: str
    view: str = ''


def string_table(strings, encoding):
    raw = [s.encode(encoding) for s in strings]
    offsets = [4 * (len(raw) + 1)]
    for item in raw:
        offsets.append(offsets[-1] + len(item))
    return struct.pack('<I', len(raw)) + struct.pack(f'<{len(offsets)}I', *offsets) + b''.join(raw)


def binary_script(tokens, names):
    return b'\xb0\xd0' + b''.join(struct.pack('<Bi', t, names.index(v) if t in (5, 7) else v)
                                  for t, v in tokens)


def classic_ani(delay):
    # One image and one frame, with a native DELAY command (12) and two opaque tail bytes.
    image = b'Interface/base.img'
    header = struct.pack('<HHI', 1, 1, len(image)) + image
    frame = struct.pack('<HHhhiiHHi', 0, 0, 0, 0, -10, 20, 1, 12, delay)
    return header + frame + b'\xc1\xd2'


def actor_and_rule_resources(edited):
    cases = []
    documents = {}

    def value(panel, path, row, col, before, after, view=''):
        cases.append(Case(panel, path, row, col, str(before), str(after), view))
        return after if edited else before

    p = 'etc/upgrade.etc'
    documents[p] = [['[table]'], [1, 0.018, 0.1, 0.033, 0.2, 0, 1, 0, 3171, value('upgrade', p, 0, 10, 2, 3)], ['[/table]']]
    p = 'etc/worlddrop.etc'
    documents[p] = [['[world drop]'], [1, 0, 3176, value('world-drop', p, 0, 4, 100, 101), 3030, 85, -1], ['[/world drop]']]
    p = 'etc/itemdropinfo_clearreward.etc'
    documents[p] = [['[gold card cost table]'], [1, value('clear-reward', p, 0, 2, 100, 101), 2, 200], ['[/gold card cost table]']]
    p = 'etc/gunnerdefaultguninfo.etc'
    documents[p] = [['[sub type]', 0], ['[integer]'], [value('gun-defaults', p, 0, 1, 4, 5), 4, 80, 81, 100, 842, 100, -1, 20, 1050], ['[/integer]']]
    p = 'etc/pvpchannellist.etc'
    documents[p] = [['[PVP CHANNEL INFO]'], [1, 1, '`Arena`', 0, value('pvp-channels', p, 0, 3, 9, 10), 0], ['[/PVP CHANNEL INFO]']]
    p = 'character/gunner/test.chr'
    documents[p] = [['[width]', value('character', p, 0, 2, 40, 41, '角色定义'), 10],
                    ['[growtype 1]'], ['[HP MAX]', value('character', p, 0, 2, 40.0, 42.5, '职业成长')]]
    p = 'equipment/character/demo.lay'
    documents[p] = [['[LAYER]', value('layers', p, 0, 2, 0, 30)], ['[waiting motion]', '`Stay.ani`']]
    p = 'monster/test.mob'
    documents[p] = [['[level]', value('monster', p, 0, 2, 46, 47), 46]]
    p = 'npc/test.npc'
    documents[p] = [['[small face]', '`Portrait.img`', value('npc', p, 1, 2, 11, 12)]]
    p = 'creature/test.cre'
    documents[p] = [['[skill recovery time]', value('creature', p, 0, 2, 6000, 7000)]]
    p = 'sample/test.pet'
    documents[p] = [['[gravity]', value('pet', p, 0, 2, 1500, 1400)]]
    p = 'passiveobject/test.obj'
    documents[p] = [['[piercing power]', value('object', p, 0, 2, 1000, 800)]]
    p = 'aicharacter/test/test.aic'
    documents[p] = [['[think term]', value('ai-character', p, 0, 2, 200, 180)]]
    p = 'passiveobject/demo.ptl'
    documents[p] = [['[gravity]', value('particle', p, 0, 2, 20, 25)], ['[x axis]'], ['[move type]', '`[straight line]`'],
                    ['[move variable 1]', 10, 20], ['[life time]', 1000], ['[object]', '`demo.ani`', -1], ['[/object]']]
    p = 'data/skill/fighter.sd'
    documents[p] = [['[int]'], ['`nf create distance`', value('skill-data', p, 0, 2, 120, 130)], ['[/int]'],
                    ['[float]'], ['`nf create scale`', 1.25], ['[/float]']]
    p = 'data/ui/newresult.sd'
    documents[p] = [['[int]'], ['`rankx`', value('ui-data', p, 0, 2, 305, 315)], ['`ranky`', 283], ['[/int]']]
    return cases, documents


def scene_and_sequence_resources(edited):
    cases = []
    documents = {}

    def value(panel, path, row, col, before, after):
        cases.append(Case(panel, path, row, col, str(before), str(after)))
        result = after if edited else before
        return f'`{result}`' if isinstance(result, str) else result

    p = 'map/demo.til'
    documents[p] = [['[image]', '`map.img`', 0], ['[pass type]'], [0, value('tile', p, 0, 1, 0, 2)] + [0] * 12, ['[/pass type]']]
    p = 'worldmap/demo.wdm'
    documents[p] = [['[dungeon]', 21, -1], ['[/dungeon]'],
                    ['[minimap points]', value('worldmap', p, '@X', 2, 560, 561), 62], ['[/minimap points]']]
    p = 'town/demo.twn'
    documents[p] = [['[area]', 0, '`demo.map`', '`[minimap rect]`', value('town', p, '@左', 2, 40, 42),
                     50, 80, 90, '`[/minimap rect]`', '`[normal]`'], ['[/area]']]
    p = 'etc/minimap.mm'
    documents[p] = [['[town]'], ['[index]', 1], ['[area]'], ['[index]', 0], ['[type]', 0],
                    ['[real rect]', value('minimap', p, '@左', 2, 9, 11), 157, 1557, 355],
                    ['[project rect]', 372, 242, 438, 268], ['[npc]', 8, 1335, 173], ['[/area]'], ['[/town]']]
    p = 'dungeon/demo.tlk'
    documents[p] = [['[talk name]', '`battle start`'], ['[commands]'], [10, '`[wait]`', value('talk', p, 2, 1, 200, 220)], ['[/commands]']]
    p = 'creature/demo.wrd'
    documents[p] = [['[ambient]'], ['[all]'], [value('word', p, 0, 1, 'hello', 'hi')], ['[/all]'], ['[/ambient]']]
    p = 'etc/guide/demo.gdata'
    documents[p] = [['[index]', 30], ['[new page]'], ['[text]', 10, 265, 310, 0, value('tutorial-page', p, 4, 1, 'guide text', 'guide edit')]]
    p = 'etc/pvppracticecombo/replay/demo.rep'
    documents[p] = [['[my position]', value('practice-replay', p, 0, 1, 468, 480), 226, 0, 1], ['[apc position]', 634, 227, 0, 1]]
    p = 'monster/test/action/stay.act'
    documents[p] = [['[MOTION]'], ['[BASE ANI]', value('action', p, 0, 2, '../animation/body.ani', '../animation/idle.ani')], ['[/MOTION]'],
                    ['[TRIGGER]'], ['[FRAME]', 7, 7], ['[/TRIGGER]']]
    p = 'monster/test/attackinfo/hit.atk'
    documents[p] = [['[damage bonus]', value('attack', p, 0, 2, 20, 25)], ['[attack type]', '`[physic]`'], ['[attack enemy]', 1]]
    p = 'aicharacter/test/ai/destination.ai'
    documents[p] = [['[ai pattern]'], ['`[think]`', '`[event]`', '`==`', 1], ['`[true]`', '`[return]`', 0],
                    ['`[false]`', '`[return]`', value('ai', p, '@失败返回值', 2, -1, 2)], ['[/ai pattern]']]
    p = 'character/test/animation/idle.ani.als'
    documents[p] = [['[use animation]', '`Aura.ani`', '`a`'], ['[add]', 0, value('animation-layers', p, '@叠加层号', 2, -10, -20), '`a`']]
    p = 'map/demo.map'
    documents[p] = [['[passive object]'], [100, value('map', p, 0, 0, 120, 135), 150, 0], ['[/passive object]']]
    p = 'dungeon/demo.dgn'
    cases.append(Case('dungeon', p, 0, 0, 'false', 'true'))
    role = 0 if edited else -1
    documents[p] = [['[maze info]'], ['[size]', 2, 1], ['[greed]', '`BBEE`'],
                    ['[map specification]', 0, 0, 10], ['[/map specification]'],
                    ['[start map]', 0, 0], ['[/start map]'], ['[boss map]', role, role], ['[/boss map]']]
    documents['map/map.lst'] = [[10, '`demo.map`']]
    return cases, documents


def extended_resources(edited, version):
    extra = [
        Case('equip', 'equipment/trainingblade.equ', 0, 2, '15', '18'),
        Case('avatar', 'equipment/character/fighter/avatar/belt/training.equ', 0, 2, '8', '9'),
        Case('cashshop', 'etc/newcashshop.etc', 0, 3, '1', '2'),
        Case('key-input', 'aicharacter/cuwaki/key/a.key', 1, 2, '100', '135'),
        Case('key-index', 'skill/rdarkeyindex.dat', 3, 0, '3', '9'),
    ]
    level, variant, count, delay, right = [int(c.after if edited else c.before) for c in extra]
    # Each list is one native line: bare bracketed tags, integer tokens, or quoted strings.
    layouts = [
        [['[minimum level]', level], ['[equipment type]', '`[weapon]`', 22],
         ['[equipment physical attack]', 108, 96]],
        [['[variation]', variant, 2], ['[equipment type]', '`[waist avatar]`', 0],
         ['[layer variation]', 1950, '`belt_c`']],
        [['[item]'], [100001, 7274, count, 0, 0, 100, '`+10 Ticket`', 0, 0], ['[/item]']],
        [['[input]'], ['`a`', 30], ['`time`', delay]],
    ]
    script_cases = list(extra[:4])
    if version >= 3:
        additional = [
            Case('consumable', 'stackable/test_tonic.stk', 0, 2, '100', '120'),
            Case('recipe', 'stackable/recipe/test_design.stk', '@材料 1 · 数量', 2, '12', '16'),
            Case('skill', 'skill/gunner/test_beam.skl', 0, 2, '25', '28'),
            Case('shop', 'itemshop/demo.shp', 1, 1, '-1', '27669'),
            Case('quest', 'quest/demo.qst', 1, 2, '2', '3'),
            Case('animation', 'character/test/animation/demo.ani', 0, 3, '80', '110'),
        ]
        limit, material, learning, slot, quantity, ms = [int(c.after if edited else c.before) for c in additional]
        extra.extend(additional)
        script_cases.extend(additional)
        layouts.extend([
            [['[stack limit]', limit], ['[stackable type]', '`[waste]`', 4], ['[cool time]', 10000]],
            [['[stackable type]', '`[recipe]`', 1], ['[int data]'], [1, 3042, material, 1, 12474, 1, 0],
             ['[/int data]'], ['[string data]'], ['`[weaving]`'], ['[/string data]']],
            [['[required level]', learning], ['[maximum level]', 30], ['[consume MP]', 35, 88],
             ['[pre required skill]', 5, 2], ['[/pre required skill]']],
            [['[NPC]', 25], ['[type]', '`[weapon shop]`'], ['[sell item]'], [27664, slot, 27065], ['[/sell item]']],
            [['[npc index]', 12], ['[level]', 8, 99], ['[type]', '`[meet npc]`'], ['[int data]', 2], ['[/int data]'],
             ['[reward type]', '`[item]`'], ['[reward int data]', 0, 100, 3171, quantity], ['[/reward int data]']],
            [['[FRAME MAX]', 1], ['[FRAME000]'], ['[IMAGE]', '`Interface/base.img`', 0], ['[IMAGE POS]', 0, 0], ['[DELAY]', ms]],
        ])
    documents = dict(zip([c.path for c in script_cases], layouts, strict=True))
    if version >= 4:
        additional, actors_and_rules = actor_and_rule_resources(edited)
        extra.extend(additional)
        documents.update(actors_and_rules)
    if version >= 5:
        new_cases, scenes_and_sequences = scene_and_sequence_resources(edited)
        extra.extend(new_cases)
        documents.update(scenes_and_sequences)
    if version >= 6:
        from resource_design_rule_fixtures import rule_resources
        from resource_record_fixtures import record_books
        for batch, layouts in (record_books(Case, edited), rule_resources(edited, Case)):
            extra.extend(batch)
            documents.update(layouts)
    if version >= 7:
        from resource_record_fixtures import spatial_layouts
        additional, spatial = spatial_layouts(Case, edited)
        extra.extend(additional)
        documents.update(spatial)
        p = 'itemshop/itemshop.lst.jpn'
        extra.append(Case('locale-index', p, 0, 1, 'base.shp', 'edited.shp'))
        documents[p] = [[12, '`edited.shp`' if edited else '`base.shp`']]
    if version >= 8:
        from resource_variant_fixtures import variant_layouts
        from resource_design_drop_fixtures import drop_resources
        from resource_record_fixtures import act1_rules
        more, variants = variant_layouts(Case, edited)
        extra.extend(more)
        documents.update(variants)
        drop_cases, drop_layouts, _ = drop_resources(edited, Case)
        legacy_cases, legacy_layouts = act1_rules(Case, edited)
        for batch, layouts in [(drop_cases, drop_layouts), (legacy_cases, legacy_layouts)]:
            extra.extend(batch)
            documents.update(layouts)
        p = 'etc/native-boundary.etc'
        extra.append(Case('native-fields', p, 0, 2, '17', '19'))
        documents[p] = [['[unmapped rule]', 19 if edited else 17, 25], ['[/unmapped rule]']]
        p = 'equipment/native-boundary.equ'
        extra.append(Case('native-fields', p, 0, 2, '25', '27', '原生区段 [unknown property] · 1'))
        documents[p] = [['[minimum level]', 15], ['[unknown property]', 27 if edited else 25, 80], ['[/unknown property]']]
    if version >= 9:
        from resource_variant_fixtures import variant_v9_layouts
        more, variants = variant_v9_layouts(Case, edited)
        extra.extend(more)
        documents.update(variants)
    text = {}
    scripts = {}
    for path, lines in documents.items():
        text[path] = ''.join(' '.join(map(str, line)) + '\r\n' for line in lines)
        script = []
        for line in lines:
            for term in line:
                if isinstance(term, int):
                    script.append((2, term))
                elif isinstance(term, float):
                    script.append((4, struct.unpack('<i', struct.pack('<f', term))[0]))
                elif term.startswith('`'):
                    script.append((7, term[1:-1]))
                else:
                    script.append((5, term))
        scripts[path] = script
    labels = ['UP', 'DOWN', 'LEFT', 'RIGHT', 'SKILL', 'ATTACK', 'JUMP', 'CREATURE', 'BUFF']
    text[extra[4].path] = ''.join(f'{right if i == 3 else i} ({label})\r\n' for i, label in enumerate(labels))
    return extra, text, scripts


def attachments(binary, edited):
    encoding = 'big5' if binary else 'gbk'
    old = '第二行'
    new = '新內容' if binary else '新内容'
    cases = [
        Case('plain-text', 'stackable/stackablenumbersection.txt', 1, 2, old, new),
        Case('tool-config', 'monster/demo/animation/config.dat', 0, 2, r'C:\AI\Script', r'D:\AI\Design'),
        Case('rich-text', 'aicharacter/doc/demo.rtf', '@文字', 2, 'Hello', 'Revised'),
        Case('xml', 'character/swordman/dsanimation/settings.xml', '@@gridwidth', 2, '20', '24'),
        Case('image', 'interface/test/resource.img', 0, 3, '2', '5'),
    ]
    line, path, page, width, x_offset = [c.after if edited else c.before for c in cases]
    config = bytearray(1080)
    config[:len(path)] = path.encode('ascii')
    config[257:269] = b'C:\\AI\\Sprite'
    config[-8:] = bytes.fromhex('01000000EE1A2F07')
    image = bytearray(72)
    image[:16] = b'Neople Image Fil'
    struct.pack_into('<11i', image, 24, 1, 1, 16, 5, 1, 1, 4, int(x_offset), 3, 12, 12)
    image[-4:] = bytes.fromhex('2299DDFF')
    rtf = r"{\rtf1\ansi\ansicpg949\b " + page + r"\b0\par \'c7\'d1}"
    xml = '<settings>\r\n <framecopy value="2559747" />\r\n <option value="-4144960" gridwidth="' + width + '" gridheight="20" />\r\n</settings>\r\n'
    payloads = [
        ('// index\r\n' + line + '\r\n\r\nend\n').encode(encoding), bytes(config),
        rtf.encode('ascii') + b'\0', xml.encode('ascii'), bytes(image),
    ]
    return cases, dict(zip([c.path for c in cases], payloads, strict=True))


def static_attachments(edited):
    def block(kind, flags, body):
        raw = struct.pack('<BHH', kind, flags, 7 + len(body)) + body
        return struct.pack('<H', zlib.crc32(raw) & 65535) + raw

    cases = [
        Case('rar', 'passiveobject/test/bottom.rar', '@成员名', 2, 'frame.txt', 'scene-frame.txt'),
        Case('executable', 'passiveobject/test/resizer.exe', '@映像次版本', 2, '2', '5'),
        Case('shortcut', 'character/weapon.lnk', '@图标索引', 2, '0', '2'),
        Case('empty', 'character/mage/animation/zrr_ani/doll_mad/a.a', 0, 1, '', '41 42'),
    ]
    filename, minor, icon, blank = [c.after if edited else c.before for c in cases]
    name = filename.encode('ascii')
    payload = b'fixture\n'
    file_header = struct.pack('<IIBIIBBHI', len(payload), len(payload), 2, zlib.crc32(payload),
                              0x563A3E00, 20, 0x30, len(name), 0x20) + name
    rar = (b'Rar!\x1a\x07\0' + block(0x73, 0, bytes(6)) + block(0x74, 0x8000, file_header)
           + payload + block(0x7b, 0, b''))
    # An inert PE image header with no entry point or code, and a zero-size resource section.
    pe = bytearray(512)
    pe[:2] = b'MZ'
    struct.pack_into('<I', pe, 60, 64)
    pe[64:68] = b'PE\0\0'
    struct.pack_into('<HHIIIHH', pe, 68, 0x14c, 1, 0, 0, 0, 224, 0x0102)
    struct.pack_into('<H', pe, 88, 0x10b)
    struct.pack_into('<II', pe, 88 + 32, 4096, 512)
    struct.pack_into('<HH', pe, 88 + 44, 1, int(minor))
    struct.pack_into('<II', pe, 88 + 56, 4096, 512)
    struct.pack_into('<I', pe, 88 + 92, 16)
    pe[312:317] = b'.rsrc'
    lnk = bytearray(76)
    lnk[:20] = bytes.fromhex('4C0000000114020000000000C000000000000046')
    struct.pack_into('<I', lnk, 20, 0x84)
    struct.pack_into('<iI', lnk, 56, int(icon), 1)
    lnk.extend(struct.pack('<H', 4) + 'Demo'.encode('utf-16le') + bytes(4))
    return cases, {cases[0].path: rar, cases[1].path: bytes(pe), cases[2].path: bytes(lnk),
                   cases[3].path: bytes.fromhex(blank)}


def fixture_content(binary, edited=False, version=1):
    encoding = 'big5' if binary else 'gbk'
    old_name, new_name = ('舊劍', '鐵劍') if binary else ('旧剑', '铁剑')
    cases = [
        Case('gold-cap', 'etc/goldlimitbylevel.etc', 0, 1, '100000', '100001'),
        Case('skill-points', 'etc/sptable.etc', 1, 1, '60', '61'),
        Case('index', 'equipment/equipment.lst', 0, 1, 'iron.equ', 'steel.equ'),
        Case('strings', 'equipment/equipment.chn.str', 0, 1, old_name, new_name),
        Case('button-skin', 'ui/expertjob.cbt', 1, 1, '87', '92'),
    ]
    gold, sp, path, name, hover = [c.after if edited else c.before for c in cases]
    text = {
        cases[0].path: '// gold\r\n[gold limit from level]\r\n1\t' + gold + '\r\n2\t200000\r\n[/gold limit from level]\r\n',
        cases[1].path: '// SP\n[sp table]\n1 0\n2 ' + sp + '\n[/sp table]\n',
        cases[2].path: '// index\r\n1001\t\x60' + path + '\x60\r\n1002\t\x60wood.equ\x60\r\n',
        cases[3].path: '// names\r\nname_001>' + name + '\r\nname_002>木' + ('劍' if binary else '剑') + '\r\n',
        cases[4].path: '[CHANGEABLE BUTTON]\r\n\x60[img path]\x60 \x60Interface/popup02.img\x60\r\n\x60[button index]\x60 86 ' + hover + ' 88 86\r\n[/CHANGEABLE BUTTON]\r\n',
    }
    more_scripts = {}
    if version >= 2:
        extra, more_text, more_scripts = extended_resources(edited, version)
        cases.extend(extra)
        text.update(more_text)
    content = {path: value.encode(encoding) for path, value in text.items()}
    if version >= 3:
        classic = Case('animation', 'character/test/animation/classic.ani', 0, 3, '80', '110')
        cases.append(classic)
        content[classic.path] = classic_ani(int(classic.after if edited else classic.before))
    content['sample/unrelated.bin'] = b'\xff\x00\x10\xffUNTOUCHED'
    if version >= 8:
        from resource_variant_fixtures import variant_binary
        more, variants = variant_binary(Case, edited, classic_ani)
        cases.extend(more)
        content.update(variants)
        opaque = Case('native-bytes', 'sample/opaque.bin', 0, 3, '10', '20')
        cases.append(opaque)
        content[opaque.path] = bytes.fromhex('FF 00 ' + (opaque.after if edited else opaque.before) + ' FE')
    if version >= 9:
        log = Case('plain-text','equipment/character/fighter/avatar/belt/diagnostic.log',1,2,'诊断已记录','记录已复核')
        cases.append(log)
        content[log.path] = ('[找不到属性]\t<3::name>\r\n' + (log.after if edited else log.before) + '\r\n').encode('utf-8')
    if version >= 6:
        additional, items = attachments(binary, edited)
        cases.extend(additional)
        content.update(items)
        if version >= 7:
            from resource_design_language_fixtures import language_resources
            for more, raw in (static_attachments(edited), language_resources(edited, Case)):
                cases.extend(more)
                content.update(raw)
            config_path = additional[1].path
            inspection = Case('inspect', config_path, '@0431', 2, '000000EE1A2F07', '000000EE1A2F09', '结构待识别')
            cases.append(inspection)
            if edited:
                content[config_path] = content[config_path][:-1] + bytes([9])
        slot = Case('string-table', 'stringtable.bin', 12, 1, 'smoke-text', 'roundtrip-text')
        cases.append(slot)
    if binary:
        names = ['[gold limit from level]', '[/gold limit from level]', '[sp table]', '[/sp table]',
                 'iron.equ', 'wood.equ', '[CHANGEABLE BUTTON]', '[img path]', 'Interface/popup02.img',
                 '[button index]', '[/CHANGEABLE BUTTON]', 'unused string']
        if version >= 6:
            names.append(slot.after if edited else slot.before)
        original_scripts = extended_resources(False, version)[2] if edited and version >= 5 else more_scripts
        for script in original_scripts.values():
            for kind, item in script:
                if kind in (5, 7) and item not in names:
                    names.append(item)
        if edited:
            names.append('steel.equ')
            for script in more_scripts.values():
                for kind, item in script:
                    if kind in (5, 7) and item not in names:
                        names.append(item)
        tokens = [
            [(5, names[0]), (2, 1), (2, int(gold)), (2, 2), (2, 200000), (5, names[1])],
            [(5, names[2]), (2, 1), (2, 0), (2, 2), (2, int(sp)), (5, names[3])],
            [(2, 1001), (7, path), (2, 1002), (7, 'wood.equ')],
            [(5, names[6]), (7, names[7]), (7, names[8]), (7, names[9]),
             (2, 86), (2, int(hover)), (2, 88), (2, 86), (5, names[10])],
        ]
        for case, values in zip([cases[0], cases[1], cases[2], cases[4]], tokens, strict=True):
            content[case.path] = binary_script(values, names)
        for path, values in more_scripts.items():
            content[path] = binary_script(values, names)
        content['stringtable.bin'] = string_table(names, encoding)
    elif version >= 6:
        content['stringtable.bin'] = string_table([f'string{i}' for i in range(12)] + [slot.after if edited else slot.before], encoding)
    if version >= 8 and not edited:
        from resource_design_drop_fixtures import drop_resources
        _, _, empty_paths = drop_resources(False, Case)
        for path in empty_paths:
            content[path] = b''
    return cases, content


def archive_bytes(content, binary, raw_paths=None):
    tree, body = bytearray(), bytearray(b'GAP!')
    for number, (path, payload) in enumerate(content.items(), 60):
        raw = raw_paths[path] if raw_paths is not None else path.encode('ascii')
        offset = len(body)
        padded = payload + b'\0' * (-len(payload) % 4)
        key = zlib.crc32(padded, number if binary else offset)
        body.extend(encrypt(padded, key))
        body.extend(b'GAP!')
        if binary:
            tree.extend(struct.pack('<II', number, len(raw)) + raw + struct.pack('<III', len(payload), key, offset))
        else:
            tree.extend(struct.pack('<IIIII', number, offset, len(payload), key, len(raw)) + raw)
    tree.extend(b'\0' * (-len(tree) % 4))
    key = zlib.crc32(tree, len(content))
    identity = b'resource-design-fixture'
    header = struct.pack('<I', len(identity)) + identity + struct.pack('<I', 1) if binary else b'DNF_SCRIPT_PACK'
    return header + struct.pack('<III', len(tree), key, len(content)) + encrypt(tree, key) + body + b'TAIL'


def fixture_root(output):
    root = output.resolve()
    build = Path(__file__).resolve().parents[1] / 'build'
    if not root.is_relative_to(build):
        raise ValueError('Generate these fixtures inside the current PVFStudio build/ directory')
    return root


CHINESE_STRINGS = 'equipment/equipment.chn.str'


def chinese_locale_variant(content):
    """Encode just the synthetic Chinese table as GBK, keeping the binary script table in Big5."""
    return {**content, CHINESE_STRINGS: content[CHINESE_STRINGS].decode('big5').encode('gbk')}


def prepare(output, version, chn_gbk=False):
    root = fixture_root(output)
    root.mkdir(parents=True, exist_ok=True)
    for binary, name in [(False, 'text'), (True, 'b0')]:
        suffix = '' if version == 1 else f'-v{version}'
        content = fixture_content(binary, version=version)[1]
        if binary and chn_gbk:
            suffix += '-chn-gbk'
            content = chinese_locale_variant(content)
        path = root / f'resource-design-{name}{suffix}.pvf'
        raw = archive_bytes(content, binary)
        if path.exists():
            if path.read_bytes() != raw:
                raise ValueError(f'Refusing to overwrite an existing different fixture: {path}')
        else:
            with path.open('xb') as f:
                f.write(raw)
        print(path, hashlib.sha256(raw).hexdigest(), len(raw))


def identify(path):
    for version in (1, 2, 3, 4, 5, 6, 7, 8, 9):
        for binary in (False, True):
            cases, before = fixture_content(binary, version=version)
            candidates = (before, chinese_locale_variant(before)) if binary else (before,)
            for candidate in candidates:
                raw = archive_bytes(candidate, binary)
                if path.stat().st_size == len(raw) and path.read_bytes() == raw:
                    return binary, version, cases, candidate, hashlib.sha256(raw).hexdigest()
    raise ValueError('This desktop smoke accepts only the synthetic PVFs generated by resource_design_audit.py')


def write_cases(source, target):
    _, version, cases, _, _ = identify(source)
    with target.open('x', encoding='utf-8', newline='\n') as f:
        for c in cases:
            fields = [c.panel, c.path, c.row, c.col, c.before, c.after]
            if c.view:
                fields.append(c.view)
            print(*fields, sep='\t', file=f)
    return version


def audit(source, results):
    binary, version, cases, before, digest = identify(source)
    _, after = fixture_content(binary, edited=True, version=version)
    chinese_gbk = binary and before[CHINESE_STRINGS] != fixture_content(True, version=version)[1][CHINESE_STRINGS]
    if chinese_gbk:
        after = chinese_locale_variant(after)
    source_archive = Archive.read(source)
    output = Archive.read(results / 'edited.pvf')
    expected = {p: v for p, v in after.items() if before[p] != v}
    verification = verify(source_archive, output, expected)
    lines = (results / 'resource-design-reopened.tsv').read_text(encoding='utf-8').splitlines()
    wanted = [[c.panel, c.path, c.before, c.after, c.after] for c in cases]
    if [line.split('\t') for line in lines] != wanted:
        raise ValueError('Desktop observations differ from the fixture cases')
    undo_path = results / 'resource-design-history.tsv'
    checked_history = undo_path.is_file()
    if version >= 8 or checked_history:
        history = [line.split('\t') for line in undo_path.read_text(encoding='utf-8').splitlines()]
        if history != [[c.panel, c.path, c.before, c.after] for c in cases]:
            raise ValueError('Observed Undo/Redo values differ from the fixture')
    images = [Path('reopened-panels') / f'{i:02d}-{c.panel}.png' for i, c in enumerate(cases, 1)]
    capture = version >= 4 or (results / 'reopened-panels').is_dir()
    if capture:
        for image in images:
            data = (results / image).read_bytes()
            if data[:8] != b'\x89PNG\r\n\x1a\n' or struct.unpack('>II', data[16:24]) != (1100, 780):
                raise ValueError(f'Missing full-window PNG: {image}')
    prototype_ids = set(prototype_names())
    uses = ['growth' if c.view == '职业成长' else c.panel for c in cases]
    if version >= 7 and (missing := prototype_ids - set(uses)):
        raise ValueError(f'Missing approved prototype layouts: {sorted(missing)}')
    evidence = {
        'container': source_archive.format, 'source': str(source.resolve()), 'source_sha256': digest,
        'output_sha256': hashlib.sha256(output.data).hexdigest(), 'container_verification': verification,
        'distinct_panels':len({c.panel for c in cases}),
        'distinct_prototype_uses': len(set(uses) & prototype_ids),
        'additional_panel_ids': sorted(set(uses) - prototype_ids),
        'cases': [dict(panel=c.panel, prototype_id=use if use in prototype_ids else None,
                       view=c.view, path=c.path, before=c.before, draft=c.after, reopened=c.after,
                       undo_redo_exercised=checked_history,
                       undo_observed=c.before if checked_history else None,
                       redo_observed=c.after if checked_history else None,
                       screenshot=str(image.as_posix()) if capture else None,
                       byte_encoding=('tool configuration (1080 bytes)' if c.panel in ('tool-config','inspect')
                                      else 'RAR4 file metadata' if c.panel == 'rar'
                                      else 'PE32 image metadata' if c.panel == 'executable'
                                      else 'Shell link, Unicode' if c.panel == 'shortcut'
                                      else 'raw bytes' if c.panel in ('empty','native-bytes')
                                      else 'UTF-16LE (truncated final high byte)' if c.panel == 'lua'
                                      else 'UTF-8 diagnostic log' if c.path.endswith('.log')
                                      else 'RTF Code Page 949, NUL-terminated' if c.panel == 'rich-text'
                                      else 'Neople IMG v1' if c.panel == 'image'
                                      else 'Big5 string table' if c.panel == 'string-table' and binary
                                      else 'GBK string table' if c.panel == 'string-table'
                                      else 'classic binary ANI' if c.panel == 'animation' and not after[c.path].startswith(b'\xb0\xd0')
                                      and not after[c.path].startswith(b'[')
                                      else 'B0 + Big5 stringtable' if after[c.path].startswith(b'\xb0\xd0')
                                      else 'GBK' if chinese_gbk and c.path == CHINESE_STRINGS
                                      else 'Big5' if binary else 'GBK'),
                       source_sha256=hashlib.sha256(before[c.path]).hexdigest(),
                       output_sha256=hashlib.sha256(after[c.path]).hexdigest()) for c, image, use in zip(cases, images, uses, strict=True)],
        'other_changed_entries': sorted(set(expected) - {c.path for c in cases}),
    }
    (results / 'resource-design-verified.json').write_text(json.dumps(evidence, indent=2, ensure_ascii=False), encoding='utf-8')
    if capture:
        write_html_report(results,evidence)
    print(f'{source_archive.format}: verified {len(cases)} edits in {len({c.panel for c in cases})} desktop panels, '
          f'{len(expected)} edited entries, source {digest}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest='command', required=True)
    generate = commands.add_parser('fixtures')
    generate.add_argument('output', type=Path)
    generate.add_argument('--chn-gbk', action='store_true',
                          help='Use GBK for the .chn.str entry of a separate binary fixture')
    generate.add_argument('--version', type=int, choices=(1, 2, 3, 4, 5, 6, 7, 8, 9), default=9)
    check = commands.add_parser('verify')
    check.add_argument('source', type=Path)
    check.add_argument('results', type=Path)
    args = parser.parse_args()
    if args.command == 'fixtures':
        prepare(args.output, args.version, args.chn_gbk)
    else:
        audit(args.source, args.results)


if __name__ == '__main__':
    main()
