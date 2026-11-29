"""Native rule records used by the two independent synthetic desktop archive flavors."""


def rule_resources(edited, case_type):
    cases, documents = [], {}

    def cell(panel, path, row, column, before, after):
        cases.append(case_type(panel, path, row, column, str(before), str(after)))
        chosen = after if edited else before
        return f'`{chosen}`' if isinstance(chosen, str) else chosen

    p = 'etc/itemdropinfo_monster_hell.etc'
    documents[p] = [['[item drop ref table]'], [1, 0, 3], [2, 1, cell('drop', p, 1, 3, 3, 4)], ['[/item drop ref table]']]
    p = 'etc/hellparty.etc'
    documents[p] = [['[hellparty monster group]'], ['[group index]', 3], ['[group]', '`B`', cell('hell-group', p, 0, 1, 412, 416), 0, 730, 1]]
    p = 'etc/deathtower.etc'
    documents[p] = [['[reward card num]'], [1], [cell('death-tower', p, 1, 1, 2, 3)], [3], ['[/reward card num]']]
    p = 'etc/serverparameter.etc'
    documents[p] = [['[party user number exp bonusrate]', 1, cell('exp-rules', p, 1, 1, 2, 3), 3, 4]]
    p = 'etc/compoundavatar_swordman.etc'
    documents[p] = [['[material]', 2], [21, 1], [22, cell('avatar-compose', p, 1, 2, 3, 5)]]
    p = 'etc/disjoint.etc'
    documents[p] = [['[cube index]'], ['`[no element]`'], [3037], [cell('dismantle', p, 1, 1, 3038, 3041)], ['[/cube index]']]
    p = 'etc/invalidname.etc'
    documents[p] = [['[one byte range]', 0, cell('name-constraints', p, 0, 2, 32, 31)], ['[/one byte range]']]
    p = 'etc/slangname.etc'
    documents[p] = [['[slang]'], ['`fixture`'], [cell('word-filter', p, 1, 1, 'sampleword', 'newword')], ['[/slang]']]
    p = 'etc/randomoption/options/demo_aura.etc'
    documents[p] = [['[level]', 1], ['[item aura]', '`magical attack`', '`+`', 4, 100,
                    '`magical attack`', '`+`', cell('random-affix', p, 1, 3, 20, 25), 302]]
    p = 'etc/materialitemwithnpc.tbl'
    documents[p] = [['[npc]'], [1, '`Fixture NPC`'], [cell('npc-materials', p, 1, 1, 2, 3), '`Vendor NPC`'], ['[/npc]']]
    p = 'etc/towerofdespair.etc'
    documents[p] = [['[each layer matching dungeon]'], [1, 11008], [2, cell('tower-floors', p, 1, 2, 11009, 11019)]]
    p = 'etc/premiumlist.etc'
    documents[p] = [['[type]', 8], ['[items]'], [14, 2], [15, cell('premium-rules', p, 1, 2, 3, 4)]]
    return cases, documents
