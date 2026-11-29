"""Derive allowed edits from the original payload, independent of the Java serializer."""
import re
import struct

ENCODINGS = ('ascii', 'utf-8', 'gbk', 'cp949', 'big5', 'cp1252')
INTEGER = re.compile(r'-?\d+\Z')
DECIMAL = re.compile(r'-?\d+\.\d+[fF]?\Z')


def number_edit(value):
    if INTEGER.fullmatch(value) and abs(int(value)) < 2147483647:
        return str(int(value) + 1)
    if DECIMAL.fullmatch(value):
        suffix = value[-1] if value.endswith(('f','F')) else ''
        return str(float(value.rstrip('fF')) + 1) + suffix
    if re.fullmatch(r'0x[\da-fA-F]{2}', value):
        return '0x%02X' % ((int(value, 16) + 1) % 256)
    return None


def text_encodings(old,new):
    seen=set()
    for codec in ENCODINGS:
        try:
            pair=(old.encode(codec),new.encode(codec))
        except UnicodeEncodeError:
            continue
        if pair not in seen:
            seen.add(pair)
            yield pair


def alternatives(body,old,new):
    """Yield native offsets and exact before/after bytes before the GUI is allowed to edit."""
    if body.startswith(b'\xb0\xd0'):
        for tag,fmt in ((2,'<i'),(4,'<f')):
            try:
                parse=int if tag==2 else float
                left,right=[struct.pack(fmt,parse(n.rstrip('fF'))) for n in (old,new)]
            except (ValueError,OverflowError,struct.error):
                continue
            needle=bytes([tag])+left
            for m in re.finditer(re.escape(needle),body[2:]):
                if m.start()%5==0: yield (m.start()+3,left,right)
    else:
        for left,right in text_encodings(old,new):
            if not left:continue
            numeric=INTEGER.fullmatch(old) or DECIMAL.fullmatch(old)
            pattern=re.escape(left)
            if numeric:pattern=rb'(?<![\d.\w+-])'+pattern+rb'(?![\d.\w])'
            for match in re.finditer(pattern,body):
                yield match.start(),left,right


def targeted(cells,body,table):
    import zlib
    if not cells:return None
    c=cells[0];panel=c['panel'];old=c['before']
    def spec(c,new,offset,left,right):
        if body[offset:offset+len(left)]!=left:raise ValueError((panel,offset,left))
        return dict(**c,after=new,patches=[(offset,left.hex(),right.hex())])
    def named(label,c):
        return dict(c,row='@'+label)
    if panel=='dungeon' and not c['view'] and old=='false' and c['path'].endswith('chn_dragon_dungeon_02_in_cave.dgn(diff)'):
        marker=struct.unpack_from('<I',body,473)[0]
        st,en=struct.unpack_from('<II',table,4+marker*4)
        if table[4+st:4+en]!=b'[/boss map]' or body[462:472]!=struct.pack('<BiBi',2,4,2,0):
            raise ValueError('Unexpected native maze boss positions')
        return spec(c,'true',472,b'',struct.pack('<BiBi',2,0,2,0))
    if panel=='dungeon' and not c['view'] and old=='false' and c['path']=='dungeon/act1/lorien.dgn':
        block=re.search(rb'(?is)\[boss map\](\s*2\s+1\s+2\s+0)(?=\s*\[/boss map\])',body)
        if not block:raise ValueError('Lorien first maze boss coordinates differ from baseline')
        return spec(c,'true',block.end(1),b'',b' 0 0')
    if panel=='equip' and c['view']=='原生字段':
        m=re.search(rb'\[creation rate\]\s+(0)\b',body)
        if not m:raise ValueError('Equipment creation rate is absent')
        return spec(dict(c,row='@[creation rate] · 1 / 1',before='0',field='[creation rate]'),'3',m.start(1),b'0',b'3')
    if panel=='squirrel' and c['path']=='sqr/character/atfighter/nut.nut' and not body.strip() and not old:
        return spec(named('语句正文',c),'return 13',len(body),b'',b'return 13')
    if panel=='empty' and body==b'':
        return spec(c,'41 42',0,b'',b'AB')
    if panel=='shortcut':
        return spec(named('图标索引',c),'2',56,struct.pack('<i',int(old)),struct.pack('<i',2))
    if panel=='executable':
        at=struct.unpack_from('<I',body,60)[0]+24+46
        c=dict(named('映像次版本',c),before=str(struct.unpack_from('<H',body,at)[0]))
        return spec(c,'5',at,struct.pack('<H',int(c['before'])),b'\x05\0')
    if panel=='image':
        c=next(x for x in cells if x['row']==0 and x['col']==3)
        old=c['before']
        if struct.unpack_from('<I',body,32)[0] not in (14,15,16):return None
        return spec(c,str(int(old)+1),52,struct.pack('<i',int(old)),struct.pack('<i',int(old)+1))
    if panel=='string-table':
        c=next(c for c in cells if c['before'].endswith('.ani'));old=c['before'];idx=c['row']
        start,end=struct.unpack_from('<II',body,4+4*idx)
        new=old.replace('Down','Town') if 'Down' in old else old[:-5]+'2.ani'
        return spec(c,new,4+start,old.encode('ascii'),new.encode('ascii'))
    if panel=='rar' and old.isascii():
        # RAR4 file header CRC covers type, flags, sizes, and the stored member name.
        pos=7
        while pos+7<=len(body):
            typ,flags,size=struct.unpack_from('<BHH',body,pos+2)
            if typ==0x74:
                header=body[pos:pos+size]
                name_at=header.index(old.encode('ascii'))
                new=old[:-5]+'2'+old[-4:]
                edited=bytearray(header)
                edited[name_at:name_at+len(old)]=new.encode('ascii')
                struct.pack_into('<H',edited,0,zlib.crc32(edited[2:]) & 65535)
                return spec(c,new,pos,header,bytes(edited))
            pos+=size
        return None
    if panel=='key-index':
        c=next(c for c in cells if c['col']==0)
        ids={int(v['before']) for v in cells if v['col']==0}
        new=str(max(ids)+20)
    elif panel=='tile':
        c=cells[0];new='1' if c['before']!='1' else '2'
    elif panel=='sample-tutorial':
        c=next(c for c in cells if c['before'].startswith('1차전직'));new=c['before'].replace('18렙','19레벨')
    elif panel=='word' and old.startswith('<') and len(cells)>1:
        new=cells[1]['before']
    elif panel in ('sample-avatar-compose','avatar-compose'):
        new='[gunner]' if old!='[gunner]' else '[fighter]'
    elif panel in ('squirrel','tool-config','plain-text'):
        if panel=='squirrel':new=old.replace('SoulCS','SoulDS')
        elif panel=='tool-config':new=old.replace('weapon','Weapon')
        else:new=old+' 2'
        if new==old:return None
    elif panel=='rich-text':
        # Control words such as ansicpg129 have a numeric suffix without preceding whitespace.
        for cell in cells:
            val=cell['before']
            if not val.isascii() or not val.isdigit():continue
            match=re.search(rb'\\[A-Za-z]+('+val.encode()+rb')(?![0-9])',body)
            if match:
                replacement=str(int(val)+1)
                return spec(cell,replacement,match.start(1),val.encode(),replacement.encode())
        return None
    elif panel=='action' and body.startswith(b'\xb0\xd0') and table:
        count=struct.unpack_from('<I',table)[0]
        vals={}
        for i in range(2,len(body)-4,5):
            if body[i]!=7:continue
            index=struct.unpack_from('<I',body,i+1)[0]
            start,end=struct.unpack_from('<II',table,4+index*4)
            if table[4+start:4+end]==old.encode('ascii'): vals[index]=i+1
        if not vals:return None
        suffix=old[old.rfind('.'):].lower().encode()
        for i in range(count):
            start,end=struct.unpack_from('<II',table,4+i*4)
            word=table[4+start:4+end]
            if word.lower().endswith(suffix) and word.isascii() and word.startswith(b'..') and i not in vals:
                prev,at=next(iter(vals.items()))
                return spec(c,word.decode(),at,struct.pack('<I',prev),struct.pack('<I',i))
        return None
    else:return None
    old=c['before']
    possibilities=list(alternatives(body,old,new))
    if possibilities:return dict(**c,after=new,patches=[(i,l.hex(),r.hex()) for i,l,r in possibilities])
    return None



def choose(cells,body,table=None):
    specific=targeted(cells,body,table)
    if specific:return specific
    offers=[]
    for c in cells:
        old=c['before']
        if not old or len(old)>190 or any(ord(x)<32 for x in old):continue
        number=number_edit(old)
        if number is None:
            if any(s in old for s in ('\\','/', '<', '>', '[', ']')):continue
            new=(old+'2')
        else:new=number
        priority=0 if number is not None else 100
        if any(n in c['field'] for n in ('编号','ID','索引','等级','类型','键','变量名')):priority+=4
        if old in ('0','1','-1'):priority+=3
        offers.append((priority,c['row'],c['col'],old,new,c))
    for _,_,_,old,new,c in sorted(offers,key=lambda x:x[:3]):
        matches=list(alternatives(body,old,new))
        if matches:return dict(**c,after=new,patches=[(i,l.hex(),r.hex()) for i,l,r in matches])
    return None


def exact_changed(original,exported,specs):
    patches=[[(i,bytes.fromhex(left),bytes.fromhex(right)) for i,left,right in s['patches']] for s in specs]

    def matches(src,dst,pending):
        if not pending:return original[src:]==exported[dst:]
        for slot in pending:
            for at,left,right in patches[slot]:
                if at<src or original[at:at+len(left)]!=left:continue
                end=dst+at-src
                if exported[end:end+len(right)]!=right or original[src:at]!=exported[dst:end]:continue
                if matches(at+len(left),end+len(right),pending-{slot}):return True
        return False

    if exported==original or not matches(0,0,set(range(len(specs)))):
        raise ValueError('Export does not equal the declared native field replacement')
    return exported
