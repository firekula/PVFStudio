"""Executable-language source fixtures are stored as raw source bytes in both synthetic PVFs."""


def language_resources(edited, case_type):
    lua_path = 'monster/demo/ai/movecommand.lua'
    nut_path = 'sqr/character/demo/logic.nut'
    cases = [
        case_type('lua', lua_path, 0, 2, '10', '12'),
        case_type('squirrel', nut_path, 0, 2, 'ready', 'wait'),
    ]
    number = cases[0].after if edited else cases[0].before
    word = cases[1].after if edited else cases[1].before
    lua = f'--[=[ if fake > 10 then ]=]\r\nfunction MoveCommand.Enter(value)\r\n if value > {number} then\r\n  return "go"\r\n end\r\nend'
    squirrel = f'/* "ready" is a separate comment */\r\nfunction decide(obj) {{\r\n local state = "{word}";\r\n return state;\r\n}}\r\n'
    return cases, {
        lua_path: lua.encode('utf-16le')[:-1],
        nut_path: squirrel.encode('ascii'),
    }
