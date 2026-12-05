import os, re, struct, subprocess
raw=open(os.environ["SAMPLE"],"rb").read()
nals=lambda data: re.split(rb"\x00\x00(?:\x00)?\x01",data)[1:]
sps,pps=[next(n for n in nals(raw[12:12+struct.unpack_from("<I",raw)[0]]) if n[0]&31==k) for k in (7,8)]
class Bits:
 def __init__(self,n): self.b="".join(f"{x:08b}" for x in n[1:].replace(b"\0\0\3",b"\0\0")); self.i=0
 def u(self,n=1):
  a=int(self.b[self.i:self.i+n],2); self.i+=n; return a
 def ue(self):
  n=0
  while not self.u(): n+=1
  return (1<<n)-1+(self.u(n) if n else 0)
 def se(self):
  n=self.ue(); return (n+1)//2 if n%2 else -n//2
b=Bits(sps); profile,cons,level,sid=b.u(8),b.u(8),b.u(8),b.ue()
seq={}
if profile==100:
 seq["chroma_format_idc"]=b.ue()
 assert seq["chroma_format_idc"]==1 and b.ue()==b.ue()==b.u()==b.u()==0
else: seq["chroma_format_idc"]=1
seq["log2_max_frame_num_minus4"]=b.ue()
seq["pic_order_cnt_type"]=b.ue()
if seq["pic_order_cnt_type"]==0: seq["log2_max_pic_order_cnt_lsb_minus4"]=b.ue()
else: assert seq["pic_order_cnt_type"]==2
pic={"num_ref_frames":b.ue()}
seq["gaps_in_frame_num_value_allowed_flag"]=b.u()
pic["picture_width_in_mbs_minus1"]=b.ue()
pic["picture_height_in_mbs_minus1"]=b.ue()
seq["frame_mbs_only_flag"]=b.u()
assert seq["frame_mbs_only_flag"]
seq["direct_8x8_inference_flag"]=b.u()
b=Bits(pps); assert b.ue()==0 and b.ue()==sid
flags=dict(entropy_coding_mode_flag=b.u(),pic_order_present_flag=b.u())
assert b.ue()==0
l0,l1=b.ue(),b.ue()
flags.update(weighted_pred_flag=b.u(),weighted_bipred_idc=b.u(2))
pic.update(pic_init_qp_minus26=b.se(),pic_init_qs_minus26=b.se(),chroma_qp_index_offset=b.se())
flags.update(deblocking_filter_control_present_flag=b.u(),constrained_intra_pred_flag=b.u(),redundant_pic_cnt_present_flag=b.u())
pic["second_chroma_qp_index_offset"]=pic["chroma_qp_index_offset"]
if "1" in b.b[b.i+1:]:
 flags["transform_8x8_mode_flag"]=b.u()
 assert not b.u()
 pic["second_chroma_qp_index_offset"]=b.se()
print(profile,level,seq,pic,flags,l0,l1)
init=dict(pic,**{"seq_fields.bits."+k:v for k,v in seq.items()},**{"pic_fields.bits."+k:v for k,v in flags.items()})
open("rebuild.c","w").write('#include "va_h264.h"\n#include <stdio.h>\nint main(void){\nVAPictureParameterBufferH264 p={'+','.join(f'.{k}={v}' for k,v in init.items())+'};\n'+f'''
VASliceParameterBufferH264 slice={{0}};
unsigned char data[1024];
struct asl_h264_access_unit u={{.data=data,.capacity=sizeof(data)}};
if(asl_h264_write_parameters(&u,&p,&slice,VAProfileH264{ {100:"High",77:"Main",66:"ConstrainedBaseline"}[profile]},854,480,{l0},{l1})) return 1;
return fwrite(data,1,u.size,stdout)==u.size ? 0:1;
}}
''')
subprocess.run("gcc -Wall -Wextra -Werror rebuild.c bitstream.c h264_bitstream.c va_h264.c decode_client.c -o rebuild",shell=True,check=True)
params=subprocess.check_output(["./rebuild"])
with open("rebuilt.bin","wb") as f:
 pos=0
 while pos<len(raw):
  size,pts=struct.unpack_from("<Iq",raw,pos); pos+=12
  data=raw[pos:pos+size]; pos+=size
  ns=nals(data)
  if any(n[0]&31 in (7,8) for n in ns):
   assert all(n==sps if n[0]&31==7 else n==pps for n in ns if n[0]&31 in (7,8))
   data=params+b"".join(b"\0\0\0\1"+n for n in ns if n[0]&31 not in (7,8))
  f.write(struct.pack("<Iq",len(data),pts)+data)
