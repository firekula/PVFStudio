"""Independent monster drop pools and shared native table layouts covered in version 8."""


def drop_resources(edited, case_type):
    pool = 'etc/independentdrop/67_glig_master.etc'
    empty = 'etc/independentdrop/113_itrenog_normal.etc'
    extra = 'etc/itemdropinfo_monseter_extra.etc'
    common = 'etc/itemdropinfo_common.etc'
    cases = [
        case_type('independent-drop', pool, 1, 1, '4', '6'),
        case_type('independent-drop', empty, 0, 0, '', '7001'),
        case_type('drop', extra, 1, 3, '2', '3'),
        case_type('drop', common, 1, 2, '125', '150'),
    ]
    documents = {
        pool: [['[list]'], [410067, 1], [410036, 6 if edited else 4], ['[/list]']],
        empty: [['[list]'], [7001, 1], ['[/list]']] if edited else [],
        'etc/independentdrop.lst': [[67, '`IndependentDrop/67_glig_master.etc`'],
                                    [113, '`IndependentDrop/113_itrenog_normal.etc`']],
        extra: [['[item drop ref table]'], [1, 0, 4], [2, 1, 3 if edited else 2], ['[/item drop ref table]']],
        common: [['[gold drop ref table]'], [1, 100, 5], [2, 150 if edited else 125, 5], ['[/gold drop ref table]']],
    }
    return cases, documents, (empty,)
