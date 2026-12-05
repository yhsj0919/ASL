import ctypes as c, fcntl, hashlib, mmap, os, struct
lib = c.CDLL("/tmp/asl-codec-client/libasl_decode.so", use_errno=True)
u, p, t = c.c_uint32, c.c_void_p, c.c_int64
class Surface(c.Structure):
    _fields_ = [("fd", c.c_int), ("width", u), ("height", u), ("stride", u), ("rows", u), ("uv", c.c_size_t), ("size", c.c_size_t)]
class Frame(c.Structure):
    _fields_ = [("pts", t), ("flags", u)]
def bind(name, args, result=c.c_int):
    f = getattr(lib, "asl_decoder_" + name)
    f.argtypes, f.restype = args, result
    return f
open_decoder = bind("open", [c.c_char_p,u,u,u,u,u], p)
close_decoder = bind("close", [p], None)
surface = bind("surface", [p,u,c.POINTER(Surface)])
submit = bind("submit", [p,c.c_char_p,c.c_size_t,t])
receive = bind("receive", [p,u,c.POINTER(Frame)])
drain, flush = bind("drain", [p]), bind("flush", [p])
def check(value):
    if value < 0 or value is None: raise OSError(c.get_errno(), os.strerror(c.get_errno()))
    return value
packets=[]
with open(os.environ["SAMPLE"], "rb") as f:
    while header:=f.read(12):
        size, pts=struct.unpack("<Iq",header)
        packets.append((f.read(size),pts))
d=check(open_decoder(os.fsencode(os.environ["DD_VENC_SOCKET"]),854,480,896,480,1048576))
surfaces=[Surface(),Surface()]
for i,s in enumerate(surfaces):
    assert check(surface(d,i,c.byref(s))) == 0
    assert (s.width,s.height,s.stride,s.rows,s.uv,s.size)==(854,480,896,480,430080,645120)
images=[mmap.mmap(s.fd,s.size) for s in surfaces]
try:
    def run(offset):
        frames=[]; hashes=[]
        def pull():
            i=len(frames)%2
            result=Frame()
            rc=check(receive(d,i,c.byref(result)))
            if rc==1: return False
            if result.flags&1:
                frames.append(result.pts)
                fcntl.ioctl(surfaces[i].fd,0x40086200,struct.pack("=Q",1))
                s=surfaces[i]; img=images[i]; visible=b"".join(img[row*s.stride:row*s.stride+s.width] for row in range(s.rows*3//2)); hashes.append(hashlib.sha256(visible).hexdigest())
                fcntl.ioctl(surfaces[i].fd,0x40086200,struct.pack("=Q",5))
            return bool(result.flags&2)
        for data,pts in packets:
            for _ in range(100):
                if check(submit(d,data,len(data),pts+offset))==0: break
                pull()
            else: raise TimeoutError("submit")
            pull()
        for _ in range(100):
            if check(drain(d))==0: break
            pull()
        else: raise TimeoutError("drain")
        for _ in range(100):
            if pull(): break
        else: raise TimeoutError("EOS")
        print("counts",len(frames),len(set(hashes)),"PTS",frames[:12],frames[-8:]); open(os.environ["RESULT"],"w").write(repr(list(zip(frames,hashes))))
        print("NV12 frames",len(frames),"unique NV12 hashes",len(hashes),"PTS",frames[0],frames[-1])
        return frames,hashes
    run(0)
finally:
    close_decoder(d)
    for s,image in zip(surfaces,images):
        assert os.fstat(s.fd).st_size>=s.size
        image.close()
        os.close(s.fd)

