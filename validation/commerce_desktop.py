"""UI verification for localized item choices and native NPC merchandise, with independent original-byte assertions."""
import argparse
import hashlib
import json
import struct
from pathlib import Path
import subprocess
from resource_design_audit import archive_bytes
from verify_pvf import Archive, verify
from remaining_variant_cases import inventory
from original_panel_suite import ROOT

def digest(value):
    return hashlib.sha256(value).hexdigest()

def exercise(source, product, npk, output, binary):
    dest=output.resolve()
    if dest.exists() or not dest.is_relative_to(ROOT/'build'):
        raise ValueError('Use a new directory under build')
    original=Archive.read(source)
    sample='DOF86' if binary else 'DNFS1C2'
    if digest(original.data)!=inventory()[sample]:
        raise ValueError('Expected registered '+sample+' original')
    entries={e.path:e for e in original.entries}
    item='stackable/cash/bell_lethe2.stk'
    shop='itemshop/recipe1.shp'
    paths=[item,shop,'stackable/stackable.lst','stackable/potion_sharpeye.stk','stackable/potion_ogrepower.stk','stackable/ptn_whispermana.stk',
           'string.lst','stackable/stackable.chn.str','npc/npc.lst','npc/rothon.npc','npc/npc.chn.str','town/town.lst','town/hendonmyre.twn',
           'town/town.chn.str','map/hendonmyre/hendon_city.map','map/map.chn.str','itemshop/itemshop.lst','stackable/cash/candle_goldwax.stk',
           'itemshop/equipmentshop_dungeon1.shp','map/sunderlandpoison/b801.map','npc/delilah.npc']
    if binary:
        item='stackable/twdf/cash/avatar_roulette/avatar_roulette_coin.stk'
        paths=[item,'stringtable.bin','n_string.lst','stackable/stackable.kor.str']
    bodies={p:original.plaintext(entries[p]) for p in paths}
    expected={}
    if binary:
        original_body=bodies[item];old=struct.pack('<BiBi',9,13,10,6260);new=struct.pack('<BiBi',9,13,10,391725)
        if original_body.count(old)!=1:raise ValueError('Unexpected binary reference')
        expected[item]=original_body.replace(old,new)
    else:
        for p,old,new in [(item,b'[name] <13::name_109>',b'[name] <13::name_1016>'),(shop,b'\r\n1016\t',b'\r\n1026\t')]:
            if bodies[p].count(old)!=1:raise ValueError('Unexpected original '+p)
            expected[p]=bodies[p].replace(old,new)
        if expected[item].count(b'[attach type] `[trade]`')!=1:raise ValueError('Unexpected binding type')
        expected[item]=expected[item].replace(b'[attach type] `[trade]`',b'[attach type] `[free]`')
        for old,new in [(b'[field image] `Item/FieldImage.img` 21',b'[field image] `Item/FieldImage.img` 22'),
                        (b'[minimum level] 1',b'[minimum level] 67')]:
            if expected[item].count(old)!=1:raise ValueError('Unexpected scalar in original')
            expected[item]=expected[item].replace(old,new)
    dest.mkdir()
    fixture=dest/'real-shop-and-item.pvf'
    fixture.write_bytes(archive_bytes(bodies,True));del original
    app=product.resolve()/'app'
    jar=app/'lib/pvf-studio.jar';product_hash=digest(jar.read_bytes())
    out=dest/'results';config=dest/'config';config.mkdir()
    cmd=[str(app/'jbr/bin/java.exe'),f'@{app/"bin/pvf-studio.vmoptions"}',f'-Xbootclasspath/a:{app/"lib/nio-fs.jar"}',
         f'-Dpvf.studio.home={app}',f'-Didea.config.path={config}',f'-Didea.system.path={dest/"system"}',
         f'-Didea.log.path={dest/"log"}',f'-Didea.plugins.path={dest/"plugins"}','-Didea.is.integration.test=true',
         '-Dpvf.smoke.commerce=true',f'-Dpvf.smoke.shopB0={str(binary).lower()}',f'-Dpvf.smoke.shopNpk={npk.resolve()}','-cp',f'{app/"lib/platform-loader.jar"};{jar}',
         'studio.pvf.product.PvfStudioMain','--smoke',str(fixture),str(out)]
    with (dest/'desktop.log').open('w',encoding='utf8') as log:
        subprocess.run(cmd,stdout=log,stderr=subprocess.STDOUT,timeout=240,check=True)
    if 'PVF_STUDIO_COMMERCE_OK' not in (dest/'desktop.log').read_text('utf8',errors='replace'):
        raise ValueError('Desktop did not finish')
    result=verify(Archive.read(fixture),Archive.read(out/'edited.pvf'),expected)
    if result['changed_entries']!=len(expected):raise ValueError('Unexpected change count')
    report=dict(source=str(source),original_sha256=inventory()[sample],product_sha256=product_hash,original_entries=paths,
                displayed=(out/'commerce-values.txt').read_text('utf8').splitlines(),container=result)
    if digest(jar.read_bytes())!=product_hash:raise ValueError('Product changed during UI verification')
    (out/'commerce-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(out/'commerce-verified.json')

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('output',type=Path)
    parser.add_argument('--binary',action='store_true')
    parser.add_argument('--source',type=Path,default=Path('F:/DNFS1C2/Script.pvf'))
    parser.add_argument('--npk',type=Path,default=Path('F:/DNFS1C2/ImagePacks2'))
    parser.add_argument('--product',type=Path,default=ROOT/'pvf-product/build/product/PVFStudio-0.15.27')
    a=parser.parse_args();exercise(a.source,a.product,a.npk,a.output,a.binary)
