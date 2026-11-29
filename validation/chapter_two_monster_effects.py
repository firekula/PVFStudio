"""Index native monster attachment sites in a previously traced Chapter Two factory.

Run chapter_two_monster_factory.py first, then:
python validation/chapter_two_monster_effects.py --image DNF.exe --factory OUT/factory --output OUT/effects

Reads only the verified client image and factory TSVs. A virtual +0xF8 site is an attachment
candidate, not necessarily a visible actor effect. The receiver, PVF motion slot, state, offset
and removal condition must be checked in the caller. Preloaded paths alone do not count.
"""
import argparse
import csv
from collections import defaultdict
import re
from functools import lru_cache
from pathlib import Path

from chapter_two_monster_factory import Constructors, Factory


def rows(path):
    with path.open(encoding="utf-8", newline="") as stream:
        return list(csv.DictReader(stream, delimiter="\t"))


def addresses(values):
    return ",".join(f"{value:x}" for value in sorted(values))


class AttachmentTrace:
    def __init__(self, client):
        self.client = client

    @lru_cache(None)
    def instruction(self, address):
        pos = address - self.client.base
        return next(self.client.cs.disasm_lite(self.client.image[pos:pos + 15], address, count=1), None)

    @lru_cache(None)
    def flow(self, start):
        pending = [start]
        visited = {}
        unresolved = set()
        calls = set()
        while pending:
            ip = pending.pop()
            while start <= ip < min(start + 0x7400, self.client.text_end) and ip not in visited:
                if len(visited) >= 4500:
                    raise ValueError(f"flow budget exceeded at {start:x}")
                decoded = self.instruction(ip)
                if not decoded:
                    unresolved.add(ip)
                    break
                _, size, op, args = decoded
                visited[ip] = (op, args)
                if op in {"ret", "retf", "int3", "iretd", "ud2"}:
                    break
                if op == "call" and args.startswith("0x"):
                    calls.add(int(args, 16))
                if op.startswith("j"):
                    if args.startswith("0x"):
                        target = int(args, 16)
                        if start <= target < start + 0x7400:
                            pending.append(target)
                        elif op == "jmp":
                            calls.add(target)
                    else:
                        # MSVC places these jump tables following the reachable case blocks.
                        match = re.search(r"\*4 \+ (0x[0-9a-f]+)\]", args)
                        targets = []
                        if match:
                            table = int(match[1], 16)
                            for index in range(128):
                                target = self.client.word(table + index * 4)
                                if not start <= target < min(table, start + 0x7400):
                                    break
                                targets.append(target)
                        if targets:
                            pending.extend(targets)
                        else:
                            unresolved.add(ip)
                    if op == "jmp":
                        break
                ip += size
        add = {site for site, (op, args) in visited.items() if op == "call" and args.endswith(" + 0xf8]")}
        remove = {site for site, (op, args) in visited.items() if op == "call" and args.endswith(" + 0xfc]")}
        return add, remove, unresolved, calls

    @lru_cache(None)
    def tree(self, entry, lower):
        found, removed, indirect, visited = set(), set(), set(), set()
        pending = [entry] if entry else []
        while pending:
            address = pending.pop()
            if address in visited:
                continue
            if len(visited) >= 200:
                raise ValueError(f"call-tree budget exceeded at {entry:x}")
            visited.add(address)
            add, remove, unknown, calls = self.flow(address)
            found.update(add)
            removed.update(remove)
            indirect.update(unknown)
            pending.extend(sorted(target for target in calls if lower <= target < 0x805500 and target not in visited))
        return found, removed, indirect, visited


def classify_sites(registry, outdir):
    # The classifications describe only the rebuilt Chapter Two image, not other executable layouts.
    evidence = {}
    for group in rows(Path(__file__).with_name("chapter_two_monster_effect_branches.tsv")):
        for site in group["native_calls"].split(","):
            evidence[group["phase"], int(site, 16)] = (group["scope"], group["trigger_and_preview"])
    hits = defaultdict(list)
    for row in registry:
        for phase, field in (("state entry", "enter_tree_F8"), ("constructor", "constructor_F8")):
            for token in filter(None, row[field].split(",")):
                hits[phase, int(token, 16)].append(row["id"])
    with (outdir / "native-effect-sites.tsv").open("w", encoding="utf-8", newline="") as result:
        tab = csv.writer(result, delimiter="\t", lineterminator="\n")
        tab.writerow(["phase", "native_call", "registered_ids", "scope", "trigger_and_preview"])
        for (phase, site), ids in sorted(hits.items()):
            scope, reason = evidence.get((phase, site), ("待核", "当前地址缺少该构建的人工核对记录"))
            tab.writerow([phase, f"{site:08X}", ",".join(ids), scope, reason])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--image", required=True, type=Path)
    parser.add_argument("--factory", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    registry = rows(args.factory / "factory.tsv")
    roster = {r["constructor"]: r for r in rows(args.factory / "constructors.tsv")}
    client = Constructors(Factory(args.image))
    trace = AttachmentTrace(client)
    args.output.mkdir(parents=True, exist_ok=True)
    with (args.output / "registered-native-effects.tsv").open("w", newline="", encoding="utf-8") as file:
        out = csv.writer(file, delimiter="\t", lineterminator="\n")
        out.writerow(["id", "mob", "class", "constructor", "constructor_F8", "enter_state", "update",
                      "enter_direct_F8", "enter_tree_F8", "enter_tree_FC", "indirect_jumps", "enter_methods"])
        for row in registry:
            ctor = int(row["constructor"], 16)
            klass = roster.get(row["constructor"], {})
            vt = int(klass.get("vtable", "0"), 16)
            entry = client.word(vt + 0x224) if vt else 0
            update = client.word(vt + 0x180) if vt else 0
            # Generic engine services sit outside the Chapter Two monster implementation.
            born = trace.tree(ctor, 0x6ff000)[0]
            direct = trace.flow(entry)[0] if entry else set()
            added, removed, unknown, seen = trace.tree(entry, 0x714000)
            out.writerow([row["id"], row["mob"], klass.get("class", ""), row["constructor"], addresses(born),
                          f"{entry:x}", f"{update:x}", addresses(direct), addresses(added),
                          addresses(removed), addresses(unknown), addresses(seen)])
    classify_sites(rows(args.output / "registered-native-effects.tsv"), args.output)
    print(f"{len(registry)} registered monsters indexed in {args.output}")


if __name__ == "__main__":
    main()
