# 文件与接口索引

本目录提供三个 UTF-8 TSV，用于小上下文检索；每个 path 都相对本仓库根目录。

| 文件 | 内容 | 限制 |
| --- | --- | --- |
| [files.tsv](files.tsv) | 全部 Git 跟踪文件、分组、在当前工作区是否存在 | missing 表示已跟踪但当前缺失，不要自动恢复 |
| [java-public.tsv](java-public.tsv) | 当前存在的 Java 源码 public 声明首行、类型/成员提示和行号 | 多行签名需打开源码继续读；不代表全部内部调用关系 |
| [documents.tsv](documents.tsv) | 已跟踪旧文档首标题与存在状态 | 历史标题不是当前验收结论；新手册看上级目录 |

仅纳入 Git 索引文件，不扫描用户资源、忽略目录和外部磁盘。未提交的新文件需要先按正常审查流程加入 Git 索引，下一次重建才会纳入。`present/missing` 是生成时所在工作区的快照，不是提交树状态：历史工作区曾出现未提交删除，新克隆可正常包含这些文件。2026-12-27 已按当前索引重建；新机器仍应重新生成后再依据状态列判断，不从构建输出反向猜测源码。

## 重建

从本仓库根目录把以下 Python 代码保存到临时文件并运行。只读源码和 Git 文件列表，覆盖本目录三个 TSV，不构建、不联网、不访问用户游戏资源。需要 Git 和 Python 标准库。

```python
from pathlib import Path
import csv
import io
import re
import subprocess

root = Path(subprocess.check_output(
    ['git', 'rev-parse', '--show-toplevel'], text=True).strip())
paths = sorted(p for p in subprocess.check_output(
    ['git', 'ls-files', '-z'], cwd=root).decode('utf-8').split('\0') if p)
out = root / 'docs/handbook/reference'
out.mkdir(parents=True, exist_ok=True)

def write(name, header, rows):
    stream = io.StringIO(newline='')
    writer = csv.writer(stream, delimiter='\t', lineterminator='\n')
    writer.writerow(header)
    writer.writerows(rows)
    (out / name).write_bytes(stream.getvalue().encode('utf-8'))
    print(name, len(rows))

def read(path):
    return (root / path).read_text(encoding='utf-8-sig', errors='replace')

files, public, docs = [], [], []
for path in paths:
    exists = (root / path).is_file()
    state = 'present' if exists else 'missing'
    group = path.split('/')[0] if '/' in path else '(root)'
    files.append((path, state, group, (Path(path).suffix or '-')))
    if path.endswith('.java') and exists:
        for number, line in enumerate(read(path).splitlines(), 1):
            stripped = line.strip()
            if re.match(r'public\s+', stripped):
                kind = 'type' if re.search(r'\b(class|interface|enum|record)\s+', stripped) else 'member/declaration'
                public.append((path, number, kind, stripped))
    if path.lower().endswith('.md') and not path.startswith('docs/handbook/'):
        heading = next((s.lstrip('#').strip() for s in read(path).splitlines()
                        if re.match(r'^#{1,6}\s+', s)), '') if exists else ''
        docs.append((path, state, heading))
write('files.tsv', ['path', 'state', 'group', 'extension'], files)
write('java-public.tsv', ['path', 'line', 'kind', 'first_line'], public)
write('documents.tsv', ['path', 'state', 'first_heading'], docs)
```

两次运行应得到相同字节。调用前后查看 Git diff，不手改行号去掩盖源码已变更；索引会过时，最终以当前方法实现与测试为准。
