"""Offline ACT1 state-8 visual event audit. Arguments: evidence directory, ACT1 copy.
Only the hash-pinned gameplay image is interpreted. No process or system calls.
Unknown callbacks end the path. Trace a stationary owner and one target at +240 X.
Keep only events reproduced with two different world origins.
"""
import pefile,struct,capstone,re
from pathlib import Path
import hashlib,sys
root=Path(sys.argv[1])
if hashlib.sha256((root/'DNF.exe').read_bytes()).hexdigest()!='6b4850beaf67ec61adb04ae17f119f16278dd05e97b8ffca871a9bdb547de0d5':raise ValueError("ACT1 image mismatch")
def verify(path, expected):
    if hashlib.sha256(path.read_bytes()).hexdigest()!=expected:
        raise ValueError("Unexpected ACT1 evidence: "+str(path))

verify(root/"monster-id-constructors.txt","144b2c2f273bbd742bdb93701350f59ae2f766a8580080f62f25b71ddaf79319")
verify(Path(sys.argv[2]),"bc397d1463f1f0f749bbd169400b640d0c8a5d1f6e6e97cfda797099f995ac27")
pe=pefile.PE(str(root/'DNF.exe'),fast_load=True)
mem=pe.get_memory_mapped_image()
def read(a,n=4):return mem[a-0x400000:a-0x400000+n]
def word(a):return int.from_bytes(read(a),'little')
md=capstone.Cs(capstone.CS_ARCH_X86,capstone.CS_MODE_32)
def dis(a,n):return list(md.disasm(read(a,n),a))


def ctor(a):
 for ins in dis(a,500):
  if ins.mnemonic=="ret":break
  m=re.fullmatch(r'dword ptr \[e\w\w\], (0x[\da-f]+)',ins.op_str)
  if ins.mnemonic=='mov' and m and 0x980000<int(m[1],16)<0xab0000:
   vt=int(m[1],16)
   if 0x400000<word(vt+0x154)<0x980000:return vt
cs={int(x):ctor(int(y,16)) for x,y in [s.split() for s in (root/'monster-id-constructors.txt').read_text().splitlines()]}
from verify_pvf import Archive
a=Archive.read(Path(sys.argv[2]))
d={e.path:e for e in a.entries}
def src(p):return a.plaintext(d[p]).decode("cp949","replace").replace('\r','')
def clean(p):return re.sub(r'\s+',' ',re.sub('//.*','',src(p)))

from unicorn import *
from unicorn.x86_const import *
from functools import lru_cache
from collections import Counter
u=Uc(UC_ARCH_X86,UC_MODE_32)
u.mem_map(0x400000,(len(mem)+4095)&~4095,UC_PROT_READ|UC_PROT_EXEC)
u.mem_write(0x400000,mem)
obj=0x2000000
ani=obj+0x5000
vec=ani+0x1000
target=vec+0x1000
stack=obj+0x1f000
u.mem_map(obj,0x20000,UC_PROT_READ|UC_PROT_WRITE)
u.mem_map(0x3000000,0x20000,UC_PROT_READ|UC_PROT_WRITE)
u.mem_map(0,4096,UC_PROT_READ|UC_PROT_WRITE)
end=0x480000
def put(a,*v):u.mem_write(a,b''.join(struct.pack('<I',x&0xffffffff) for x in v))
def get(a):return int.from_bytes(u.mem_read(a,4),'little',signed=True)
R=u.reg_read
W=u.reg_write
@lru_cache(None)
def instruction(a):return next(md.disasm(read(a,15),a))
def string(a):
 if not 0x980000<=a<0xb80000:raise ValueError('string')
 return read(a,256).split(b'\0')[0].decode('ascii').replace('\\','/').lower()
def hook(u,pc,size,unused):
 if not 0x401000<=pc<0x980000:raise ValueError('range')
 ins=instruction(pc)
 if ins.mnemonic!='call':
  if ins.mnemonic=='jmp' and ins.op_str in ['0x4b8770','0x474cc0']:u.emu_stop()
  return
 sp=R(UC_X86_REG_ESP)
 def arg(i):return get(sp+i*4)
 def ret(n=0,value=0):
  W(UC_X86_REG_EAX,value)
  W(UC_X86_REG_ESP,sp+n*4)
  W(UC_X86_REG_EIP,pc+size)
 ecx=R(UC_X86_REG_ECX)
 op=ins.op_str
 global ticking
 if testing_range:
  if op=="0x402030":return ret(0,get(ecx))
  k=int(re.search(r'\+ (0x[0-9a-f]+|\d+)\]',op)[1],0)
  if k==396:return ret(0,1)
  if k==1380:return ret(1,1)
  if k==168:return ret(0,1)
  if k in (132,136,448,452):return ret(0,0 if ecx==obj else coords[k])
  raise ValueError(op)
 if op.startswith('0x'):
  addr=int(op,16)
  if factories is not None:
   if addr==0x91857a:return ret(0,obj)
   if ecx==obj:factories.append(addr)
   return u.emu_stop()
  if ticking and addr>=0x650000 and any(i.mnemonic in ['call','jmp'] and i.op_str=='0x4b8770' for i in dis(pc+5,38)) and all(i.mnemonic in ['mov','call','pop','ret','int3','nop'] for i in dis(pc+5,17)):return u.emu_stop()
  if read(pc+5,3) in [b'\x8b\xce\xe8',b'\x8b\xcb\xe8'] and pc+12+struct.unpack('<i',read(pc+8))[0]==0x4b8770:return u.emu_stop()
  if addr==0x433890:return ret()
  if addr==0x4a4ed0 and ecx==vec and arg(0)==0:return ret(1,vec+64)
  if addr==0x4bb100:
   ticking=True
   return ret(4)
  if addr==0x402030:
   if ecx==obj+0x1434:return ret(0,8 if ticking else 0)
   if ecx==obj+0x16f8:return ret(0,attack)
   raise ValueError('field '+hex(ecx-obj))
  if addr==0x4b8770:return u.emu_stop()
  if addr==0x474cc0:return ret()
  if addr==0x8f3f60:return ret(0,elapsed)
  if addr in (0x4b2400,):return ret(2)
  if addr==0x82ea80:return ret()
  if addr==0x404b00:return ret(1)
  if addr==0x473620:return ret(0,1)
  if addr==0x4a8310:
   if arg(0)==obj:emit('obj',arg(1),arg(3)-origin,arg(4)-origin,arg(5),arg(6),'',pc)
   return ret()
  if addr==0x6fdf50:
   emit('ani',0,arg(1)-origin,arg(2)-origin,arg(3),1,string(arg(0)),pc)
   return ret(6)
  if addr in [0x405310,0x6fbf50]:return ret()
  if addr==0x4b24f0:return ret(2)
  if 0x650000<=addr<0x710000 or 0x5c0000<=addr<0x5d0000:return
  raise ValueError(op)
 m=re.search(r'\+ (0x[0-9a-f]+|\d+)\]',op)
 if not m:raise ValueError(op)
 k=int(m[1],0)
 if ecx==obj and k in [0x330,0x334,0x514,0xd8,0x94]:
  method=word(get(obj)+k)
  if method==0x4076c0:return ret(0,ani)
  if method==0x658650:return ret()
 if k==0x3dc:return ret(0,attack)
 if k==320:return ret(0,0)
 if k==352 and attack<0:return ret(0,vec+512)
 if k==120 and attack<0:
  if frame==0:emit('lift',0,0,0,arg(2),1,'',pc)
  return ret(3)
 if k in [212,220] and attack<0:
  index=arg(0 if k==212 else 1)-0x3100000
  if 0<=index<64:emit('swap' if k==212 else 'add',index,0,0,0,1,'',pc)
  return ret(1 if k==212 else 8)
 if k==344:return ret(0,target)
 if k==396:return ret(0,1)
 if k==316 and ecx==obj:
  if attack<0:emit('end',-1,0,0,0,1,'',pc)
  return u.emu_stop()
 if k==0x390:return ret(0,8 if ticking else 0)
 if k==0x60 and not ecx:return ret(0,1)
 if k==0x98 and ecx==obj:
  put(arg(0),origin+offset);put(arg(1),origin+lane)
  return ret(7)
 if k in (132,136,140):
  if ecx not in [obj,target]:raise ValueError('position')
  return ret(0,0 if k==140 else origin+((offset if k==132 else lane) if ecx==target else 0))
 if k==168:return ret(0,1)
 if k==228:return ret(4)
 if k==224:return ret(1)
 if k==768:return ret(8)
 if k==624:
  paths.append(string(arg(0)))
  return ret(1,0x3000000+256*(len(paths)-1))
 if k==404:
  if not 0<=arg(0)<len(params):raise ValueError('int data')
  return ret(1,params[arg(0)])
 if k==616:
  ptl=paths[(arg(2)-0x3000000)//256] if arg(2) else ''
  emit('obj',arg(0),arg(4) if arg(7) in (1,4) else -arg(4),arg(5),arg(6),arg(7),ptl,pc)
  return ret(11)
 if k==628:
  emit('mob',arg(0),arg(3)-origin,arg(4)-origin,arg(5),arg(6),'',pc)
  return ret(14)
 raise ValueError('virtual '+hex(k))
u.hook_add(UC_HOOK_CODE,hook)
def emit(kind,id,x,y,z,face,path,pc):
 if kind in ('obj','mob') and id<=0:return
 if kind=='obj':
  ids.add(id)
 if max(abs(x),abs(y),abs(z))>4000 or face not in [0,1,4]:raise ValueError('coords')
 events.append((frame,kind,id,x,y,z,face,path,hex(pc)))
def run(fn,*args):
 put(stack,end,*args)
 for r in (UC_X86_REG_EDI,UC_X86_REG_ESI,UC_X86_REG_EBP,UC_X86_REG_EDX,UC_X86_REG_EAX,UC_X86_REG_EBX):W(r,0)
 W(UC_X86_REG_ESP,stack);W(UC_X86_REG_ECX,obj)
 u.emu_start(fn,end,count=2000)
# Step one callback per original frame. Do not infer events after an unsupported tick.
def trace(vt,oid,choice,n,base):
 global elapsed,ticking,attack,origin,frame,events,paths
 elapsed=0;events=[];paths=[];attack=choice;origin=base
 u.mem_write(obj,bytes(0x20000))
 put(obj,vt);put(obj+232,ani);put(obj+228,obj+0xa000);put(obj+0x18d8,target)
 put(obj+0x11b0,vec+256)
 put(obj+0x100,vec+1024)
 put(vec+1024,*range(0x3100000,0x3100040))
 put(vec+512+24,int((re.search(r'\[floating height\] (\d+)',text) or [0,0])[1]))
 put(target,vt)
 put(vec,0,vec+64,vec+68,vec+68)
 put(vec+64,attack)
 ticking=False;frame=0
 try:
  if choice>=0:run(word(vt+0x1ec),8,vec,0,0)
 except Exception as ex:
  errors['enter '+str(ex)]+=1
  if '--debug' in sys.argv:print(oid,attack,'ENTER',hex(R(UC_X86_REG_EIP)),str(ex))
 ticking=True
 for frame in range(n+int(attack<0)):
  if frame==n:put(ani+250,1)
  elapsed=sum(delays[:frame]);put(ani+228,frame)
  try:run(word(vt+0x154))
  except Exception as ex:
   errors['tick '+str(ex)]+=1
   if '--debug' in sys.argv:print(oid,attack,frame,hex(R(UC_X86_REG_EIP)),str(ex))
   break
  if events and events[-1][1]=='end':break
 return events
# Compare the Java boundary fixtures with the registered target-range callback.
testing_range=True
put(obj,cs[next(iter(k for k in cs if cs[k]))])
put(target,get(obj))
put(obj+1128*4,vec,vec+4)
put(obj+1708*4,vec+128,vec+224)
for x,y,width,inner,expected in [(241,1,4,0,1),(241,1,3,0,0),(120,1,0,0,1),(120,1,0,120,0),(240,0,0,0,0)]:
 coords={132:x,136:y,448:width,452:0}
 for j,value in enumerate([120,240,inner,0,0,30,0,30]):
  put(vec+128+32+8*j,value)
 run(word(get(obj)+1384),0,target)
 if R(UC_X86_REG_EAX)&255!=expected:raise ValueError("range fixture mismatch")
testing_range=False
errors=Counter()
def factory(id):
 global factories
 factories=[]
 try:
  run(0x56e6a0,id,0)
  if factories:return ctor(factories[0])
 finally:factories=None
factories=None
ids=set()
offset,lane=240,0
for id,file in re.findall(r'(\d+) `([^`]+)`',clean('monster/monster.lst')):
 oid=int(id);file='monster/'+file.lower().replace('\\','/')
 if oid not in cs or not file in d:continue
 text=clean(file)
 params=[int(x) for x in re.findall(r'-?\d+',next(iter(re.findall(r'\[int data\](.*?)\[/int data\]',text)),''))]
 motions=re.findall(r'\[attack motion\](.*?)\[/attack motion\]',text)
 if not motions:continue
 for i,ref in enumerate(re.findall(r'`([^`]*)`',motions[0])):
  path=file.rsplit('/',1)[0]+'/'+ref.lower().replace('\\','/')
  if path not in d:continue
  delays=[int(t) for t in re.findall(r'\[DELAY\] (\d+)',clean(path))]
  n=len(re.findall(r'\[FRAME\d+\]',clean(path),re.I))
  events1=trace(cs[oid],oid,i,n,900)
  if events1 and events1==trace(cs[oid],oid,i,n,1100):
   # Bind an integer parameter only when perturbing it changes just the emitted ID.
   offset,lane=207,11
   shifted=trace(cs[oid],oid,i,n,900)
   offset,lane=240,0
   for j,e in enumerate(events1):
    target_bound=j<len(shifted) and shifted[j]==(*e[:3],e[3]-33,e[4]+11,*e[5:])
    slot=-1
    for pos,val in enumerate(params):
     if val!=e[2] or e[1] not in ('obj','mob'):continue
     params[pos]+=7
     changed=trace(cs[oid],oid,i,n,900)
     params[pos]=val
     if j<len(changed) and changed[j]==(*e[:2],val+7,*e[3:]):slot=pos
    print('EVENT',oid,file,i,ref,*e,slot,int(target_bound),sep='\t')
if "--debug" in sys.argv:print(errors.most_common(20))

tbl={int(id):'passiveobject/'+p.lower() for id,p in re.findall(r'(\d+) `([^`]+)`',clean('passiveobject/passiveobject.lst'))}
# Follow the parameter-bound periodic creation calls into the registered child.
for parent in sorted(ids):
 v=factory(parent)
 if not v or word(v+0x154) not in (0x5cd690,0x5cc6f0) or tbl.get(parent) not in d:continue
 data=re.search(r'\[int data\] (\d+)',clean(tbl[parent]))
 if data:ids.add(int(data[1]))
for id in sorted(ids):
 v=factory(id)
 if '--debug' in sys.argv:print('PASSIVE',id,tbl.get(id),v)
 if not v or id not in tbl:continue
 file=tbl[id]
 if file not in d:continue
 text=clean(file)
 params=[int(x) for x in re.findall(r'-?\d+',next(iter(re.findall(r'\[int data\](.*?)\[/int data\]',text)),''))]
 motion=re.search(r'\[basic motion\] `([^`]+)`',text)
 if not motion:continue
 path=file.rsplit('/',1)[0]+'/'+motion[1].lower()
 if path not in d:continue
 delays=[int(t) for t in re.findall(r'\[DELAY\] (\d+)',clean(path))]
 if '--debug' in sys.argv:print('TRACE',id,path,delays)
 child=trace(v,id,-1,len(delays),900)
 if '--debug' in sys.argv:print('OUT',id,child)
 if child and child[0][:2]!=(0,"end") and child==trace(v,id,-1,len(delays),1100):
  for e in child:print('CHILD',id,file,-1,motion[1],*e,-1,0,hex(word(v+0x154)),sep='\t')
