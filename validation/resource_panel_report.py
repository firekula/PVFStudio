"""Build an offline index alongside verified desktop screenshots and the exported PVF."""
import argparse
import json
import os
import re
from html import escape
from pathlib import Path
from urllib.parse import quote


def prototype_names():
    template = (Path(__file__).resolve().parents[1] / 'docs/superpowers/specs/resource-editors-preview.html').read_text(encoding='utf-8')
    catalog = json.loads(re.search(r'<script[^>]*id="panel-data"[^>]*>(.*?)</script>', template, re.S)[1])
    return {p['id']:p['name'] for p in catalog}


def display_names():
    names = prototype_names()
    names.update({
        'guild':'公会成长','war-area':'战区开放与入场','status-rules':'异常状态数值',
        'pvp-exp':'决斗场经验','reseal':'重新封装','tutorial-tip':'教程提示',
        'client-settings':'客户端参数','chaos-shop':'混沌商店','independent-drop':'独立掉落组',
        'region-minimap':'地区小地图','native-bytes':'字节检查','native-fields':'原生区段',
        'list-operation-values':'AI 操作值字典','list-skill-names':'技能名称索引',
        'sample-dismantle':'分解晶块样例','sample-avatar-compose':'装扮合成样例',
        'sample-cashshop':'旧商城柜台样例','sample-tutorial':'韩文教程提示卡',
    })
    return names


def write_html_report(results, report):
    names = display_names()
    mode = escape(report['container'])
    rows = []
    for c in report['cases']:
        key = c.get('prototype_id') or c['panel']
        name = escape(names.get(key, key))
        url = escape(c['screenshot'], quote=True) if c.get('screenshot') else ''
        link = f'<a href="{url}" target="_blank">字段回读截图</a>' if url else '—'
        if c.get('preview_screenshot'):
            if not (results / c['preview_screenshot']).is_file():
                raise FileNotFoundError(results / c['preview_screenshot'])
            picture = escape(c['preview_screenshot'], quote=True)
            link += f'<br><a href="{picture}" target="_blank">完整资源预览</a>'
            if c.get('preview_audit'):
                audit = escape(c['preview_audit'], quote=True)
                link += f' · <a href="{audit}" target="_blank">整包核对</a>'
        history = (escape(c['undo_observed']) + ' → ' + escape(c['redo_observed'])) if c.get('undo_redo_exercised') else '未测'
        rows.append(f'<tr><th>{name}</th><td><code>{escape(c["path"])}</code></td>'
                    f'<td>{escape(c["before"])}</td><td>{history}</td><td>{escape(c["draft"])}</td>'
                    f'<td>{escape(c["reopened"])}</td><td>{link}</td></tr>')
    fixture_note = ''
    if report.get('fixture_sha256') and report['fixture_sha256'] != report.get('original_sha256'):
        fixture_note = '<p>字段回读使用原包节选。动作与贴图需另行加载，有画面验证的用例附有完整资源预览。</p>'
    html = f'''<!doctype html><html lang="zh-CN"><head><meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1"><title>PVFStudio 桌面验收 · {mode}</title>
<style>*{{box-sizing:border-box}}body{{margin:0 auto;max-width:1540px;padding:32px;font:15px/1.5 system-ui,"Microsoft YaHei",sans-serif;color:#21272d;background:#f4f3ee}}h1{{font-size:28px;margin:0 0 8px}}
nav a{{margin-right:18px}}a{{color:#1c5876}}label{{display:block;margin:22px 0 12px}}input{{font:inherit;width:min(380px,100%);padding:.45rem;border:1px solid #999;border-radius:4px}}
section{{overflow:auto;background:#fff;border:1px solid #ccc}}table{{border-collapse:collapse;width:100%}}th,td{{text-align:left;border-bottom:1px solid #ddd;padding:9px 12px}}
thead th{{background:#252f36;color:#fff;white-space:nowrap}}tbody th{{min-width:100px}}td{{max-width:430px;overflow-wrap:anywhere}}code{{font:12px/1.4 Consolas,monospace}}</style>
</head><body><h1>PVFStudio 桌面验收 · {mode}</h1><p>{len(rows)} 个用例。字段截图记录在新工作区重新打开导出 PVF 后的值。</p>{fixture_note}
<nav><a href="resource-design-verified.json">独立校验报告</a><a href="edited.pvf">本次导出的 PVF</a></nav>
<label>查找面板、路径或字段值　<input type="search" id="filter"></label>
<section><table><thead><tr><th>面板</th><th>资源路径</th><th>初始值</th><th>撤销 → 重做</th><th>重开草稿</th><th>重开新包</th><th>桌面窗口</th></tr></thead>
<tbody>{"".join(rows)}</tbody></table></section>
<script>document.querySelector("input").addEventListener("input",e=>{{const q=e.target.value.trim().toLowerCase();
for(const row of document.querySelectorAll("tbody tr"))row.hidden=!row.textContent.toLowerCase().includes(q)}});</script></body></html>'''
    (results / 'panels.html').write_text(html, encoding='utf-8')


def write_suite_index(target, paths):
    def link(path):
        return quote(Path(os.path.relpath(path.resolve(),target.parent.resolve())).as_posix(),safe='/')

    names = display_names()
    headings, cases = [], {}
    for path in paths:
        data = json.loads(path.read_text(encoding='utf-8'))
        original = data.get('original_archive')
        sample = Path(original).parent.name if original else '合成包'
        label = escape(f"{data['container']} · {sample}")
        headings.append(f'<th><a href="{link(path.parent / "panels.html")}">{label}</a></th>')
        for c in data['cases']:
            kind = c.get('prototype_id') or c['panel']
            key = (names.get(kind,kind),c.get('view',''),c['path'],c['before'],c['reopened'])
            cases.setdefault(key,{})[path] = link(path.parent / c['screenshot'])
    rows = []
    for (kind,view,asset,old,new), screenshots in cases.items():
        row = ''.join(f'<td><a href="{screenshots[p]}">重开截图</a></td>' if p in screenshots else '<td>—</td>' for p in paths)
        name = escape(kind + (' · '+view if view and view!=kind else ''))
        rows.append(f'<tr><th>{name}</th><td>{escape(asset)}</td><td>{escape(old)} → {escape(new)}</td>{row}</tr>')
    target.write_text(f'''<!doctype html><html lang="zh-CN"><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1"><title>PVFStudio 桌面导出回读</title>
<style>*{{box-sizing:border-box}}body{{margin:24px;font:14px/1.55 system-ui,"Microsoft YaHei",sans-serif;color:#202931;background:#f6f5f1}}
h1{{font-size:26px;margin:0}}a{{color:#165e80}}label{{display:block;margin:18px 0 10px}}input{{padding:6px;min-width:240px;font:inherit}}
section{{overflow:auto}}table{{background:white;border-collapse:collapse;min-width:100%}}td,th{{padding:9px;border:1px solid #d9dde0;text-align:left}}
thead th{{background:#e9edef}}td:first-of-type{{font:12px/1.5 Consolas,monospace;overflow-wrap:anywhere;min-width:160px}}td a{{white-space:nowrap}}</style>
<h1>PVFStudio 桌面导出回读</h1><p>点击列标题查看该测试包的撤销、重做、草稿和输出记录。点击单元格查看从新 PVF 读取时的真实桌面窗口。</p>
<label>查找面板、路径或数值　<input id="q" type="search"></label><section><table><thead><tr><th>面板</th><th>原生路径</th><th>编辑前 → 导出重开</th>
{"".join(headings)}</tr></thead><tbody>{"".join(rows)}</tbody></table></section>
<script>document.getElementById('q').oninput=e=>{{const q=e.target.value.trim().toLowerCase();for(const row of document.querySelectorAll('tbody tr'))row.hidden=!row.textContent.toLowerCase().includes(q)}}</script></html>''',encoding='utf-8')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--index',type=Path,help='Generate a cross-container screenshot index at this path')
    parser.add_argument('reports', nargs='+', type=Path)
    args = parser.parse_args()
    for report in args.reports:
        write_html_report(report.parent, json.loads(report.read_text(encoding='utf-8')))
    if args.index:
        write_suite_index(args.index,args.reports)
