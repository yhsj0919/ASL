import android.media.*;
import android.view.Surface;
import android.graphics.ImageFormat;
import android.hardware.HardwareBuffer;
import android.os.SystemClock;
import java.io.*;
import java.util.*;

public class SurfaceEncode {
    static native boolean blit(HardwareBuffer src,HardwareBuffer dst,int width,int height,boolean ten);
    static final int W=3840,H=2160,N=360;
    static final String ROOT="/data/local/tmp/asl-surf60";
    static String argsEncoder(boolean avc) {
        String mime=avc?"video/avc":"video/hevc";
        for(MediaCodecInfo info:new MediaCodecList(0).getCodecInfos())
            if(info.isEncoder() && info.isHardwareAccelerated() && !info.isAlias() &&
               Arrays.asList(info.getSupportedTypes()).contains(mime))return info.getName();
        throw new IllegalStateException(mime);
    }
    static void run(String mode,String profile,int rate) throws Exception {
        boolean ten=profile.equals("main10"), avc=profile.equals("high");
        boolean gpu=mode.equals("gpu");
        if(gpu)System.load("/data/local/tmp/libencgpu.so");
        boolean writer=gpu||mode.equals("writer");
        MediaExtractor x=new MediaExtractor();
        if(rate!=60 && rate!=120)throw new IllegalArgumentException("rate");
        boolean retime=rate==120 && ten;
        x.setDataSource(rate==120 && !ten ? "/data/local/tmp/asl-3840x2160.mp4" : ROOT+(ten?"-ten":"")+".mp4");
        x.selectTrack(0);
        MediaFormat in=x.getTrackFormat(0);
        MediaCodec d=MediaCodec.createDecoderByType(in.getString("mime"));
        MediaCodec e=MediaCodec.createByCodecName(argsEncoder(avc));
        MediaFormat f=MediaFormat.createVideoFormat(avc?"video/avc":"video/hevc",W,H);
        f.setInteger("color-format",MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger("profile",avc?8:ten?2:1);
        f.setInteger("bitrate",40000000);
        f.setInteger("bitrate-mode",2);
        f.setInteger("frame-rate",rate);
        f.setInteger("max-bframes",0);
        f.setInteger("i-frame-interval",1);
        f.setInteger("priority",0);
        f.setInteger("latency",1);
        System.out.println("rate="+rate+" supported="+e.getCodecInfo().getCapabilitiesForType(avc?"video/avc":"video/hevc").getVideoCapabilities().areSizeAndRateSupported(W,H,rate));
        String file=ROOT+(rate==120?"-120":"")+"-"+mode+"-"+profile+".mp4";
        MediaMuxer mux=new MediaMuxer(file,0);
        Surface target=null;
        ImageReader r=null;
        ImageWriter w=null;
        android.os.HandlerThread thread=new android.os.HandlerThread("input-release");
        java.util.concurrent.atomic.AtomicInteger released=new java.util.concurrent.atomic.AtomicInteger();
        boolean muxing=false;
        int submitted=0,sent=0,received=0,track=-1;
        long start=0,cpu=0;
        try {
            e.configure(f,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            target=e.createInputSurface();
            e.start();
            if(writer){
                r=ImageReader.newInstance(W,H,ImageFormat.PRIVATE,5,gpu?HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE:HardwareBuffer.USAGE_VIDEO_ENCODE);
                w=gpu?new ImageWriter.Builder(target).setWidthAndHeight(W,H)
                    .setHardwareBufferFormat(ten?HardwareBuffer.YCBCR_P010:HardwareBuffer.YCBCR_420_888)
                    .setUsage(HardwareBuffer.USAGE_VIDEO_ENCODE|HardwareBuffer.USAGE_CPU_WRITE_OFTEN)
                    .setMaxImages(5).build():ImageWriter.newInstance(target,5);
                thread.start();
                w.setOnImageReleasedListener(owner -> released.incrementAndGet(), new android.os.Handler(thread.getLooper()));
            }
            d.configure(in,writer?r.getSurface():target,null,0);
            d.start();
            System.out.println("codec "+d.getName()+" -> "+e.getName()+" "+mode+" "+profile);
            MediaCodec.BufferInfo b=new MediaCodec.BufferInfo();
            long[] pts=new long[N];
            boolean eof=false,done=false;
            start=SystemClock.elapsedRealtime();
            cpu=android.os.Process.getElapsedCpuTime();
            long last=start;
            while(true){
                if(SystemClock.elapsedRealtime()-last>5000)throw new IOException("stalled");
                int i=e.dequeueOutputBuffer(b,done?10000:0);
                if(i==-2){
                    MediaFormat out=e.getOutputFormat();
                    System.out.println("out profile="+out.getInteger("profile",-1));
                    track=mux.addTrack(out);
                    mux.start();
                    muxing=true;
                }else if(i>=0){
                    try {
                        if(b.size>0 && (b.flags&2)==0){
                            if(received>=sent || Math.abs(b.presentationTimeUs-pts[received])>1)
                                throw new IOException("PTS "+received+" "+b.presentationTimeUs+" expected "+pts[received]);
                            mux.writeSampleData(track,e.getOutputBuffer(i),b);
                            received++;
                            last=SystemClock.elapsedRealtime();
                        }
                    } finally {e.releaseOutputBuffer(i,false);}
                    if((b.flags&4)!=0)break;
                    continue;
                }
                if(done)continue;
                if(!eof && (i=d.dequeueInputBuffer(0))>=0){
                    int size=x.readSampleData(d.getInputBuffer(i),0);
                    eof=size<0;
                    d.queueInputBuffer(i,0,Math.max(0,size),eof?0:x.getSampleTime()/(retime?2:1),eof?4:0);
                    if(!eof){x.advance();submitted++;}
                }
                if((i=d.dequeueOutputBuffer(b,1000))>=0){
                    done=(b.flags&4)!=0;
                    if(b.size>0){
                        pts[sent++]=b.presentationTimeUs;
                        d.releaseOutputBuffer(i,b.presentationTimeUs*1000);
                        if(writer){
                            Image im;
                            while((im=r.acquireNextImage())==null){
                                if(SystemClock.elapsedRealtime()-last>4000)throw new IOException("acquire timeout");
                                Thread.sleep(0,200000);
                            }
                            try {
                                if(gpu){
                                    try(Image dst=w.dequeueInputImage();
                                        HardwareBuffer src=im.getHardwareBuffer();
                                        HardwareBuffer out=dst.getHardwareBuffer()){
                                        try(android.hardware.SyncFence a=im.getFence();
                                            android.hardware.SyncFence b2=dst.getFence()){
                                            if(a.isValid())a.awaitForever();
                                            if(b2.isValid())b2.awaitForever();
                                        }
                                        if(!blit(src,out,W,H,ten))throw new IOException("GPU transfer failed");
                                        dst.setTimestamp(im.getTimestamp());
                                        w.queueInputImage(dst);
                                    }
                                } else w.queueInputImage(im);
                            } finally {im.close();}
                        }
                    }else d.releaseOutputBuffer(i,false);
                    if(done)e.signalEndOfInputStream();
                }
            }
            long ms=SystemClock.elapsedRealtime()-start;
            System.out.printf(Locale.ROOT,"ms=%d fps=%.2f cpu=%.1f%n",ms,1000.*received/ms,100.*(android.os.Process.getElapsedCpuTime()-cpu)/ms);
            if(submitted!=N || sent!=N || received!=N)throw new IOException("lost output");
        } finally {
            System.out.println("counts="+submitted+"/"+sent+"/"+received);
            if(gpu)blit(null,null,0,0,false);
            d.release();
            if(w!=null){
                for(int i=0;i<100 && released.get()<sent;i++)Thread.sleep(5);
                System.out.println("image releases="+released.get());
                w.close();
                thread.quitSafely();
                thread.join();
            }
            if(r!=null)r.close();
            e.release();
            if(target!=null)target.release();
            if(muxing)mux.stop();
            mux.release();
            if(writer && received==N && released.get()!=sent)throw new IOException("missing input releases");
            System.out.println("released");
            x.release();
        }
    }
    public static void main(String[] args) throws Exception {try {for(int i=0;i<Integer.parseInt(args[2]);i++){
            run(args[0],args[1],args.length>3?Integer.parseInt(args[3]):60);
            Thread.sleep(350);
            Map<String,Integer> kinds=new TreeMap<>();
            for(String fd:new File("/proc/self/fd").list())try{
                String path=android.system.Os.readlink("/proc/self/fd/"+fd);
                String key=path.contains("dmabuf")?"dma":path.startsWith("anon_inode")?path:path.split(":")[0];
                kinds.put(key,kinds.getOrDefault(key,0)+1);
            }catch(android.system.ErrnoException ignored){}
            System.out.println("types="+kinds);
            System.out.println("fds="+new File("/proc/self/fd").list().length);
            try(BufferedReader in=new BufferedReader(new FileReader("/proc/self/status"))){
                String line;
                while((line=in.readLine())!=null)if(line.startsWith("VmHWM:"))System.out.println(line);
            }
        }
        } catch(Throwable t){ t.printStackTrace(); System.exit(1); }
        System.exit(0);}
}