"""Build an offline, per-panel index of independently verified original-resource GUI reports."""
import argparse
import csv
from hashlib import sha256
from html import escape
import json
import os
import re
from pathlib import Path
from urllib.parse import quote
from resource_panel_report import display_names
from replay_panel_acceptance import png


def rows(path, samples, expected_jar):
    data=json.loads(path.read_text(encoding='utf8'))
    root=path.parent
    checked=data.get('container_verification') or data.get('verification') or data
    if checked['status']!='passed':raise ValueError(f'Unverified {path}')
    if data.get('failed_cases') or data.get('failures'):raise ValueError(f'Unresolved GUI failures in {path}')
    pvf=Path(checked['output'])
    if not pvf.is_file() or sha256(pvf.read_bytes()).hexdigest()!=checked['output_sha256']:raise ValueError(f'Export digest mismatch in {path}')
    jar=data.get('product_jar_sha256') or data.get('product_sha256')
    if (root/'program.json').is_file():
        stamped=json.loads((root/'program.json').read_text(encoding='utf8'))['sha256']
        if jar and jar.lower()!=stamped.lower():raise ValueError(f'Conflicting product digests in {path}')
        jar=stamped
    if expected_jar and (jar or '').lower()!=expected_jar.lower():raise ValueError(f'Unverified product version in {path}')
    fixture_entries=None
    source_hash=data.get('original_sha256') or data.get('source_sha256')
    provenance=Path(checked['input']).with_name('source.json')
    meta=json.loads(provenance.read_text(encoding='utf8')) if provenance.is_file() else {}
    if 'cases' not in data:
        reopened=[line.split('\t') for line in (root/'resource-design-reopened.tsv').read_text('utf8').splitlines()]
        history=[line.split('\t') for line in (root/'resource-design-history.tsv').read_text('utf8').splitlines()]
        cases=[]
        for r,h in zip(reopened,history,strict=True):
            panel,entry,before,draft,output=r
            if h!=[panel,entry,before,draft] or output!=draft:raise ValueError(f'Incomplete UI evidence {path}')
            cases.append(dict(panel=panel,path=entry,before=before,draft=draft,reopened=output,redo_observed=draft))
        data['cases']=cases
    special=bool(data['cases'] and 'before_panel' in data['cases'][0])
    field_file=root/'resource-design-fields.tsv'
    observed_fields=field_file.read_text(encoding='utf8').splitlines() if field_file.exists() else []
    for i,c in enumerate(data['cases'],1):
        panel=c['before_panel'] if special else c['panel']
        if special:
            img=root/f'{i}-{panel}.png'
            view=c['reopened_panel']
            after=c['redo'];reopened=c['reopened']
            assert c['before']==c['undo']
        else:
            view=c.get('view','')
            after=c.get('redo_observed',c.get('after',c.get('reopened')))
            reopened=c.get('reopened',after)
            img=root/c.get('screenshot',f'reopened-panels/{i:02d}-{panel}.png')
            if 'undo_redo_exercised' in c and not c['undo_redo_exercised']:raise ValueError(f'No history in {path}')
            if 'draft' in c and (c['draft']!=after or reopened!=after):raise ValueError(f'Draft/export mismatch in {path}')
        png(img)
        sample=samples.get(source_hash) or samples.get(meta.get('original_sha256')) or meta.get('sample','')
        if not sample:
            sources=meta.get('archives') or data.get('sources') or meta
            possible={key:value['entries'][c['path']] for key,value in sources.items()
                      if isinstance(value,dict) and c['path'] in value.get('entries',{})}
            if len(set(possible.values()))>1:
                if fixture_entries is None:
                    from verify_pvf import Archive
                    fixture=Archive.read(Path(checked['input']))
                    fixture_entries={entry.path:entry for entry in fixture.entries}
                body_hash=sha256(fixture.plaintext(fixture_entries[c['path']])).hexdigest()
                possible={key:digest for key,digest in possible.items() if digest==body_hash}
            sample='/'.join(possible)
        yield dict(panel='dgn' if panel=='dungeon' else panel,path=c['path'],view=view,field=observed_fields[i-1] if observed_fields else c.get('field',''),
                   before=c['before'],after=after,reopened=reopened,report=path,pvf=pvf,image=img,sample=sample,jar=jar or '',
                   archive=data.get('original_archive',data.get('original','')),digest=checked['output_sha256'])


def display_value(value):
    # Keep entire game attachments in local verification outputs, not in the source-controlled ledger.
    value=str(value)
    if len(value)>160 and re.fullmatch(r'(?:[0-9A-Fa-f]{2})+',value):
        body=bytes.fromhex(value)
        return f'{len(body)} 字节，起始 {body[:8].hex(" ").upper()} …，SHA-256 {sha256(body).hexdigest()}'
    return value


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--inventory',type=Path,required=True)
    p.add_argument('--index',type=Path,required=True)
    p.add_argument('--table',type=Path,required=True)
    p.add_argument('--expect-jar-sha256',help='Require matching desktop program evidence on every report')
    p.add_argument('--from-table',type=Path,help='Reuse the JSON reports referenced in a saved evidence index')
    p.add_argument('reports',nargs='*',type=Path)
    a=p.parse_args()
    with a.inventory.open(encoding='utf8') as f:
        inventory=list(csv.DictReader(f,delimiter='\t'))
    catalog={r['group_or_suffix'] for r in inventory if r['record']=='candidate'}
    samples={r['sample_path_or_sha256']:r['sample'] for r in inventory if r['record']=='archive'}
    repo=Path(__file__).resolve().parents[1]
    reports=list(a.reports)
    if a.from_table:
        with a.from_table.open(encoding='utf8',newline='') as f:
            reports.extend(repo/r['report'] for r in csv.DictReader(f,delimiter='\t'))
    cases=[c for path in dict.fromkeys(p.resolve() for p in reports) for c in rows(path,samples,a.expect_jar_sha256)]
    panels={c['panel'] for c in cases}
    missing=sorted(catalog-panels)
    names=display_names()
    java=repo/'pvf-product/src/main/java/studio/pvf/intellij'
    for kind,src,fn in [('etc','RemainingEtcProfiles','register'),('catalog','RemainingCatalogProfiles','(?:rule|event)')]:
        for key,title in re.findall(fn+r'\("([^"]+)","([^"]+)"', (java/(src+'.java')).read_text('utf8')):
            names[kind+'-'+key]=title
    names.update({'animation-recovery':'动画副本恢复','legacy-equipment-stats':'旧版装备属性','image-recovery':'图像恢复','squirrel-placeholder':'空 Squirrel 脚本','author-reference-fragment':'作者参考片段','executable-recovery':'工具附件恢复'})
    def rel(target,base):return Path(os.path.relpath(target.resolve(),base.resolve())).as_posix()
    def link(target,label):return '<a href="'+escape(quote(rel(target,a.index.parent),safe='/'))+'">'+escape(label)+'</a>'
    rendered=[]
    build_info='<p>交付程序 SHA-256 <code>'+escape(a.expect_jar_sha256.lower())+'</code></p>' if a.expect_jar_sha256 else ''
    with a.table.open('w',encoding='utf8',newline='') as out:
        columns=['panel','path','view','field','before','after','reopened','report','image','output_sha256','sample','product_jar_sha256']
        t=csv.writer(out,delimiter='\t',lineterminator='\n');t.writerow(columns)
        for c in sorted(cases,key=lambda r:(r['panel'],r['path'],r['view'],r['field'],str(r['before']),str(r['after']),str(r['report']))):
            c=dict(c,**{k:display_value(c[k]) for k in ('before','after','reopened')})
            t.writerow([c[k] for k in columns[:7]]+[rel(c['report'],repo),rel(c['image'],repo),c['digest'],c['sample'],c['jar']])
            rendered.append('<tr><td>'+escape(names.get(c['panel'],c['panel']))+'<br><small>'+escape(c['panel'])+'</small></td><td>'+escape(c['sample'])+'</td>'+''.join('<td>'+escape(str(c[k]))+'</td>' for k in columns[1:7])+
                            '<td>'+link(c['image'],'窗口截图')+' · '+link(c['pvf'],'导出包')+' · '+link(c['report'],'字节核验')+'</td></tr>')
    a.index.write_text(f'''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>PVFStudio · 原包条目桌面验收</title><style>body{{font:15px/1.55 system-ui,"Microsoft YaHei",sans-serif;margin:26px;color:#17232c;background:#f5f5f2}}h1{{margin:0}}
input{{width:min(460px,85vw);padding:8px;font:inherit}}section{{margin-top:18px;overflow:auto;background:white}}table{{width:100%;border-collapse:collapse}}td,th{{padding:8px;border:1px solid #ccd3d7;text-align:left;min-width:55px;overflow-wrap:anywhere}}th{{background:#e4ebed;white-space:nowrap}}td:last-child{{min-width:190px}}a{{color:#0c567a}}</style>
<h1>原包条目的桌面编辑与导出重开</h1><p>七包清单中的 {len(catalog & panels)} / {len(catalog)} 种用途有原始正文的桌面回读记录。此页收录 {len(cases)} 次编辑。
“修改后”列记录输入，修复条目的“新包读回”列记录恢复后的正常面板所见值。</p>{build_info}
<label>搜索面板、资源路径或字段 <input id="q" type="search"></label><section><table><thead><tr>
<th>面板</th><th>来源样本</th><th>资源路径</th><th>视图</th><th>字段</th><th>原值</th><th>修改后</th><th>新包读回</th><th>验收文件</th></tr></thead>
<tbody>{''.join(rendered)}</tbody></table></section><script>q.oninput=()=>{{for(const r of document.querySelectorAll('tbody tr'))r.hidden=!r.textContent.toLowerCase().includes(q.value.toLowerCase())}}</script></html>''',encoding='utf8')
    print(f'{len(catalog&panels)}/{len(catalog)} route IDs, {len(cases)} verified operations; missing: {missing}')
    if missing:raise SystemExit(1)


if __name__=='__main__':main()
