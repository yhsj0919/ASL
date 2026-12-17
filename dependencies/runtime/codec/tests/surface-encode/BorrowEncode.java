import android.media.*;
import android.hardware.HardwareBuffer;
import android.graphics.ImageFormat;
import android.os.*;
import java.util.concurrent.*;
import java.util.*;

public class BorrowEncode {
    static final BlockingQueue<Integer> slots=new LinkedBlockingQueue<>();
    static final BlockingQueue<String> outputs=new LinkedBlockingQueue<>();
    static final Map<Long,Image> pending=new ConcurrentHashMap<>();
    static final Map<Long,Long> ids=new ConcurrentHashMap<>();
    static volatile Throwable failure;
    static MediaMuxer mux;
    static int track=-1;
    static int count;
    static Semaphore budget;
    static long[] times;
    static void fail(Throwable t){failure=t;t.printStackTrace();}
    // Only the real-stream probe has one encoder consumer per acquired image.
    static class Retirement implements AutoCloseable {
        final Map<Long,Boolean> cost = new HashMap<>();
        final ImageReader sink;
        final ImageWriter writer;
        int moved, slowFrames, late, nextTry;
        Retirement(boolean enable) {
            System.load("/data/local/tmp/libpool101.so");
            sink = enable ? ImageReader.newInstance(3840,2160,ImageFormat.PRIVATE,2,
                    HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE) : null;
            writer = enable ? ImageWriter.newInstance(sink.getSurface(),2) : null;
        }
        void complete(Image image, HardwareBuffer h) {
            long id = h.getId();
            if (!cost.computeIfAbsent(id, k -> DecoderPool.slow(h))) return;
            slowFrames++;
            if (count >= 120) late++;
            if (writer == null || moved >= 96 || count < nextTry) return;
            writer.queueInputImage(image);
            try (Image out = sink.acquireNextImage()) {
                if (out == null) throw new IllegalStateException("no transferred image");
                try (HardwareBuffer check = out.getHardwareBuffer()) {
                    if (check.getId() != id) throw new IllegalStateException("unexpected image");
                }
            }
            moved++;
            nextTry = count + (moved < 8 ? 1 : 24);
        }
        public void close() {
            if (writer != null) writer.close();
            if (sink != null) sink.close();
            System.out.printf("pool=%d moved=%d slow=%d late=%d%n",cost.size(),moved,slowFrames,late);
        }
    }
    static Retirement retirement;
    static class Callback extends MediaCodec.Callback {
        public void onInputBufferAvailable(MediaCodec c,int index){slots.add(index);}
        public void onError(MediaCodec c,MediaCodec.CodecException e){fail(e);}
        public void onOutputFormatChanged(MediaCodec c,MediaFormat f){
            System.out.println("output="+f);
            try {track=mux.addTrack(f);mux.start();}catch(Throwable t){fail(t);}
        }
        public void onOutputBufferAvailable(MediaCodec c,int index,MediaCodec.BufferInfo b){
            try {
                if(b.size>0 && (b.flags&2)==0){
                    times[count]=System.nanoTime();
                    MediaCodec.LinearBlock block=c.getOutputFrame(index).getLinearBlock();
                    try {mux.writeSampleData(track,block.map(),b);}finally{block.recycle();}
                    Image im=pending.remove(b.presentationTimeUs);
                    try(HardwareBuffer h=im.getHardwareBuffer()){
                        if(h.getId()!=ids.remove(b.presentationTimeUs))throw new IllegalStateException();
                        if (retirement != null) retirement.complete(im,h);
                    }finally{if(prepared.isEmpty())im.close();}
                    count++;budget.release();
                }
                if((b.flags&4)!=0)outputs.add("eos");
            }catch(Throwable t){fail(t);}finally{c.releaseOutputBuffer(index,false);}
        }
    }
    public static void main(String[] args){
        Looper.prepare();try{run(args);System.exit(0);}catch(Throwable t){fail(t);System.exit(1);}
    }
    // Keep eight acquired images alive after decoder release. The encoder only reads them.
    static final List<Image> prepared=new ArrayList<>();
    static final Semaphore requests=new Semaphore(0);
    static volatile int decoded;
    static void decodeLoad(MediaCodec decoder,MediaExtractor source,ImageReader reader,int total) {
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        int submitted=0;
        try {
            while(decoded<total && failure==null){
                if(submitted<total && requests.availablePermits()>0){
                    int slot=decoder.dequeueInputBuffer(0);
                    if(slot>=0){
                        requests.acquire();
                        if(source.getSampleTime()<0)source.seekTo(0,MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                        int bytes=source.readSampleData(decoder.getInputBuffer(slot),0);
                        if(bytes<0)throw new IllegalStateException("empty source");
                        long pts=(submitted/360)*3000000L+source.getSampleTime();
                        decoder.queueInputBuffer(slot,0,bytes,pts,++submitted==total?4:0);
                        source.advance();
                    }
                }
                int out=decoder.dequeueOutputBuffer(info,1000);
                if(out<0)continue;
                decoder.releaseOutputBuffer(out,info.size>0);
                if(info.size>0){
                    Image image;
                    long end=SystemClock.elapsedRealtime()+3000;
                    while((image=reader.acquireNextImage())==null){
                        if(SystemClock.elapsedRealtime()>end)throw new IllegalStateException("no load output");
                        Thread.sleep(0,200000);
                    }
                    image.close();
                    decoded++;
                }
                if((info.flags&4)!=0)break;
            }
        }catch(Throwable ex){fail(ex);}
    }

    // Change only allocation order around the prepared input pool. Never touch the pixels.
    static native int linuxHeap();
    static void pressure(List<HardwareBuffer> controls, boolean cpuWrite) {
        long usage=HardwareBuffer.USAGE_VIDEO_ENCODE |
                (cpuWrite ? HardwareBuffer.USAGE_CPU_WRITE_OFTEN : HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
        for (int k=0;k<10;k++)
            controls.add(HardwareBuffer.create(3840,2160,HardwareBuffer.YCBCR_420_888,1,usage));
    }
    static void releaseControls(List<HardwareBuffer> controls, List<ParcelFileDescriptor> fds)
            throws java.io.IOException {
        for (HardwareBuffer h:controls) h.close();
        controls.clear();
        for (ParcelFileDescriptor fd:fds) fd.close();
        fds.clear();
    }

    // The descriptor is borrowed only while its HardwareBuffer is held.
    static native void preallocate(android.view.Surface surface);
    static void reserveHeap(List<ParcelFileDescriptor> fds, int count) throws java.io.IOException {
        for (int i=0; i<count; ++i) {
            int fd=linuxHeap();
            if (fd<0) throw new java.io.IOException("dma_heap errno "+(-fd));
            fds.add(ParcelFileDescriptor.adoptFd(fd));
        }
    }

    static native long mapNs(HardwareBuffer h);
    static native int imageFd(HardwareBuffer h);
    static int preparedSlot(int frame) {
        if (probe.equals("blocks")) return (frame / 24) % 8;
        if (!probe.equals("permute")) return frame % prepared.size();
        // Every group of 8 sees every image. Vary submission order within a single session.
        return (frame * 3 + frame / 8) % 8;
    }
    static native long readSyncNs(HardwareBuffer h);
    static String probe = "";
    static long totalProbeNs;
    static void encodePrepared(MediaCodec e,int total,boolean parallel)throws Exception {
        if(parallel)requests.release(12);
        for(int j=0;j<total;j++){
            if(!budget.tryAcquire(3,TimeUnit.SECONDS)||failure!=null)throw new Exception("encoder stalled");
            Image image=prepared.get(preparedSlot(j));
            long pts=j*1000000L/120;
            Integer slot=slots.poll(3,TimeUnit.SECONDS);
            if(slot==null)throw new Exception("no encoder slot");
            pending.put(pts,image);
            try(HardwareBuffer h=image.getHardwareBuffer()){
                ids.put(pts,h.getId());
                HardwareBuffer input=h;
                if (probe.equals("sync")) {
                    long ns=readSyncNs(h);
                    if (ns<0) throw new IllegalStateException("read sync errno "+(-ns));
                    totalProbeNs+=ns;
                } else if (probe.equals("import")) {
                    long start=System.nanoTime();
                    Parcel p=Parcel.obtain();
                    try {
                        h.writeToParcel(p,0);
                        p.setDataPosition(0);
                        input=HardwareBuffer.CREATOR.createFromParcel(p);
                    } finally {p.recycle();}
                    totalProbeNs+=System.nanoTime()-start;
                }
                try {
                    if(input.getId()!=h.getId())throw new IllegalStateException("AHB ID changed");
                    e.getQueueRequest(slot).setHardwareBuffer(input).setPresentationTimeUs(pts)
                        .setFlags(j+1==total?4:0).queue();
                } finally {if(input!=h)input.close();}
            }
            if(parallel)requests.release();
        }
    }
    static void run(String[] args)throws Exception{
        boolean ten=args[0].equals("main10"),avc=args[0].equals("high");
        boolean parallel=args.length==10 && args[9].equals("parallel");
        boolean identical=args.length==10 && args[9].equals("blocks-idr");
        if(args.length==10 && (identical || args[9].equals("blocks") || args[9].equals("permute") || args[9].equals("sync") || args[9].equals("import"))){
            probe=identical ? "blocks" : args[9];
            if(!probe.equals("import"))System.load("/data/local/tmp/libasl_read_sync.so");
        }
        boolean pool=!probe.isEmpty() || parallel || (args.length==10 && args[9].equals("pure"));
        int rate=Integer.parseInt(args[1]);
        String mode=args.length>2 ? args[2] : "borrow";
        boolean compareAllocation=mode.equals("sampled-base") || mode.equals("sampled-configure")
                || mode.equals("sampled-start");
        if (compareAllocation && !identical)
            throw new IllegalArgumentException("allocation controls need blocks-idr");
        boolean screen = mode.equals("screen") || mode.equals("observe");
        if (screen && pool) throw new IllegalArgumentException("real stream only");
        boolean sampled=mode.equals("sampled") || compareAllocation || screen;
        int depth=args.length>3?Integer.parseInt(args[3]):8;
        int loops=args.length>4?Integer.parseInt(args[4]):1;
        if(depth<1 || depth>8 || loops<1 || (loops>1 && (ten || rate!=120)))
            throw new IllegalArgumentException("loop mode requires the 360-frame 120 Hz source and depth 1..8");
        if(pool && (!avc || rate!=120 || (!sampled && !probe.equals("permute") && !probe.equals("blocks"))))throw new IllegalArgumentException("pool expects high 120 sampled");
        int total=Math.multiplyExact(360,loops);
        // Replay client-side work after an older frame completes, without busy waiting.
        int gapUs=args.length>6?Integer.parseInt(args[6]):0;
        if(gapUs<0 || gapUs>1000000)throw new IllegalArgumentException("invalid submission delay");
        budget=new Semaphore(depth);
        times=new long[total];
        String root="/data/local/tmp/asl-surf60";
        MediaExtractor x=new MediaExtractor();
        x.setDataSource(ten?root+"-ten.mp4":rate==120?"/data/local/tmp/asl-3840x2160.mp4":root+".mp4");
        x.selectTrack(0);
        MediaFormat in=x.getTrackFormat(0);
        MediaCodec d=MediaCodec.createDecoderByType(in.getString("mime"));
        MediaCodec e=MediaCodec.createByCodecName(SurfaceEncode.argsEncoder(avc));
        System.out.println(d.getName()+" -> "+e.getName());
        MediaFormat f=MediaFormat.createVideoFormat(avc?"video/avc":"video/hevc",3840,2160);
        f.setInteger("color-format",ten?MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010:MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger("color-standard",1);
        f.setInteger("color-transfer",3);
        f.setInteger("color-range",2);
        f.setInteger("profile",avc?8:ten?2:1);
        f.setInteger("bitrate",40000000);
        f.setInteger("bitrate-mode",2);
        f.setInteger("frame-rate",rate);
        f.setInteger("max-bframes",0);
        f.setInteger("i-frame-interval",1);
        f.setInteger("priority",0);
        int operatingRate=args.length>7?Integer.parseInt(args[7]):0;
        int latency=args.length>8?Integer.parseInt(args[8]):1;
        if(operatingRate>0) f.setFloat(MediaFormat.KEY_OPERATING_RATE,operatingRate);
        if(latency>=0) f.setInteger(MediaFormat.KEY_LATENCY,latency);
        if(args.length>9 && args[9].equals("inspect")){
            System.out.println("vendor="+e.getSupportedVendorParameters());
            System.out.println("performance="+e.getCodecInfo().getCapabilitiesForType(f.getString("mime")).getVideoCapabilities().getSupportedPerformancePoints());
        }
        String parameter=args.length>10?args[9]:null;
        if(parameter!=null){
            var descriptor=e.getParameterDescriptor(parameter);
            if(descriptor==null || descriptor.getType()!=MediaFormat.TYPE_INTEGER)
                throw new IllegalArgumentException("unsupported integer parameter "+parameter);
            f.setInteger(parameter,Integer.parseInt(args[10]));
        }
        HandlerThread t=new HandlerThread("block");
        t.start();
        long usage=sampled?HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE:HardwareBuffer.USAGE_VIDEO_ENCODE;
        if (mode.equals("cached")) usage=HardwareBuffer.USAGE_CPU_READ_OFTEN | HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE;
        if (mode.equals("cpu")) usage=HardwareBuffer.USAGE_CPU_READ_OFTEN;
        if (mode.equals("both")) usage=HardwareBuffer.USAGE_VIDEO_ENCODE | HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE;
        int format=(usage & HardwareBuffer.USAGE_CPU_READ_OFTEN)!=0 ? ImageFormat.YUV_420_888 : ImageFormat.PRIVATE;
        ImageReader r=ImageReader.newInstance(3840,2160,format,8,usage);
        mux=new MediaMuxer((args.length>5?args[5]:root)+(rate==120?"-120":"")+(sampled?"-sampled-":"-borrow-")+args[0]+".mp4",0);
        List<HardwareBuffer> controls=new ArrayList<>();
        List<ParcelFileDescriptor> fds=new ArrayList<>();
        try{
            if (probe.equals("blocks")) {
                if (mode.equals("heap") || mode.equals("heap4")) {
                    reserveHeap(fds,mode.equals("heap4") ? 4 : 16);
                } else if (mode.equals("earlyfree") || mode.equals("pressure") || mode.equals("writes")) {
                    pressure(controls,mode.equals("writes"));
                }
            }
            if (screen) retirement = new Retirement(mode.equals("screen"));
            e.setCallback(new Callback(),new Handler(t.getLooper()));
            e.configure(f,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE|MediaCodec.CONFIGURE_FLAG_USE_BLOCK_MODEL);
            if(parameter!=null)e.subscribeToVendorParameters(java.util.List.of(parameter));
            e.start();
            System.out.println("input="+e.getInputFormat());
            d.configure(in,r.getSurface(),null,0);
            if (mode.equals("sampled-configure")) preallocate(r.getSurface());
            d.start();
            if (mode.equals("sampled-start")) preallocate(r.getSurface());
            // Identical pressure in all three arms, removed before timed encoding.
            if (compareAllocation) reserveHeap(fds,16);
            long start=SystemClock.elapsedRealtime(),cpu=android.os.Process.getElapsedCpuTime();
            ImageReader loadReader=null;
            Thread load=null;
            MediaCodec.BufferInfo b=new MediaCodec.BufferInfo();
            boolean eof=false;
            int sent=0,cycle=0,submitted=0;
            while(failure==null){
                int i;
                if(!eof && (i=d.dequeueInputBuffer(0))>=0){
                    int n=x.readSampleData(d.getInputBuffer(i),0);
                    if(n<0 && cycle+1<loops){
                        cycle++;
                        x.seekTo(0,MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                        n=x.readSampleData(d.getInputBuffer(i),0);
                    }
                    eof=n<0;
                    // Feed one sync access unit into different decoder outputs to control for image complexity.
                    long pts=identical ? submitted*1000000L/rate :
                            cycle*360000000L/rate+x.getSampleTime()/(ten&&rate==120?2:1);
                    d.queueInputBuffer(i,0,Math.max(n,0),eof?0:pts,eof?4:0);
                    submitted++;
                    if(!eof && !identical)x.advance();
                }
                if((i=d.dequeueOutputBuffer(b,1000))<0)continue;
                if(b.size>0){
                    d.releaseOutputBuffer(i,b.presentationTimeUs*1000);
                    Image im;
                    long end=SystemClock.elapsedRealtime()+3000;
                    while((im=r.acquireNextImage())==null){
                        if(SystemClock.elapsedRealtime()>end)throw new Exception("no image");
                        Thread.sleep(0,200000);
                    }
                    if(!budget.tryAcquire(5,TimeUnit.SECONDS)){im.close();throw new Exception("depth timeout");}
                    if(sent>=depth && gapUs>0)TimeUnit.MICROSECONDS.sleep(gapUs);
                    if(pool){
                        budget.release();
                        try(android.hardware.SyncFence fence=im.getFence()){
                            if(fence.isValid()&&!fence.awaitForever())throw new Exception("prepare fence");
                        }
                        if (probe.equals("permute") || probe.equals("blocks")) {
                            try (HardwareBuffer h=im.getHardwareBuffer()) {
                                long[] maps=new long[9], syncs=new long[9];
                                for (int z=0;z<maps.length;z++) {
                                    maps[z]=mapNs(h);
                                    syncs[z]=readSyncNs(h);
                                    if (maps[z]<0 || syncs[z]<0)
                                        throw new IllegalStateException("mapping/sync errno "+(-maps[z])+"/"+(-syncs[z]));
                                }
                                Arrays.sort(maps);
                                Arrays.sort(syncs);
                                System.out.println("map_ns="+maps[4]+" min="+maps[0]+" sync_ns="+syncs[4]);
                                int fd=imageFd(h);
                                System.out.println("slot="+prepared.size()+" id="+h.getId()+" usage="+h.getUsage()
                                    +" info="+(fd<0 ? "error "+fd : java.nio.file.Files.readAllLines(java.nio.file.Path.of("/proc/self/fdinfo/"+fd))));
                            }
                        }
                        prepared.add(im);
                        if(prepared.size()<8)continue;
                        d.release();
                        d=null;
                        if (probe.equals("blocks")) {
                            if (mode.equals("late")) pressure(controls,false);
                            if (mode.equals("earlyfree") || !fds.isEmpty()) releaseControls(controls,fds);
                        }
                        if(parallel){
                            x.seekTo(0,MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                            loadReader=ImageReader.newInstance(3840,2160,ImageFormat.PRIVATE,8,HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
                            d=MediaCodec.createDecoderByType(in.getString("mime"));
                            d.configure(in,loadReader.getSurface(),null,0);
                            d.start();
                            final MediaCodec codec=d;
                            final ImageReader target=loadReader;
                            load=new Thread(()->decodeLoad(codec,x,target,total),"decode-load");
                            load.start();
                        }
                        System.out.println("prepared="+prepared.size()+" parallel="+parallel);
                        start=SystemClock.elapsedRealtime();
                        cpu=android.os.Process.getElapsedCpuTime();
                        encodePrepared(e,total,parallel);
                        System.out.println("extra_ns_per_frame="+totalProbeNs/total);
                        break;
                    }
                    pending.put(b.presentationTimeUs,im);
                    try(HardwareBuffer h=im.getHardwareBuffer(); android.hardware.SyncFence fence=im.getFence()){
                        ids.put(b.presentationTimeUs,h.getId());
                        if(sent==0)System.out.println("format="+h.getFormat()+" usage="+h.getUsage());
                        if(fence.isValid()&&!fence.awaitForever())throw new Exception("fence");
                        Integer slot=slots.poll(3,TimeUnit.SECONDS);
                        if(slot==null)throw new Exception("no slot");
                        e.getQueueRequest(slot).setHardwareBuffer(h).setPresentationTimeUs(b.presentationTimeUs)
                            .setFlags(++sent==total?4:0).queue();
                    }
                    if(sent==total)break;
                }else d.releaseOutputBuffer(i,false);
                if((b.flags&4)!=0)break;
            }
            if(outputs.poll(5,TimeUnit.SECONDS)==null||failure!=null||count!=total||!ids.isEmpty()||!pending.isEmpty())throw new Exception("incomplete "+count);
            long ms=SystemClock.elapsedRealtime()-start;
            long used=android.os.Process.getElapsedCpuTime()-cpu;
            if(load!=null){
                int atFinish=decoded;
                load.join(10000);
                System.out.println("decodedAtFinish="+atFinish+" decoded="+decoded);
                if(load.isAlive()||failure!=null||decoded!=total)throw new Exception("incomplete parallel decode");
                loadReader.close();
            }
            int low=total;
            for(int j=0,k=0;j<total && times[j]+5000000000L<=times[total-1];j++){
                while(k<total && times[k]<times[j]+5000000000L)k++;
                low=Math.min(low,k-j);
            }
            if(low<total)System.out.println("min5="+low/5.0);
            long[] gaps=new long[total-15];
            for(int j=10;j<total-5;j++)gaps[j-10]=times[j]-times[j-1];
            Arrays.sort(gaps);
            System.out.println("depth="+depth+" p50_ms="+gaps[gaps.length/2]/1e6+" p95_ms="+gaps[gaps.length*95/100]/1e6);
            System.out.println("fps="+total*1000./ms+" cpu="+100.*used/ms);
        }finally{
            e.release();t.quitSafely();t.join();
            System.out.println("ids="+ids.size());
            System.out.println("count="+count+" pending="+pending.size());
            for(Image im:pending.values())im.close();
            if(d!=null)d.release();
            for(Image image:prepared)image.close();
            if (retirement != null) retirement.close();
            r.close();x.release();
            releaseControls(controls,fds);
            if(track>=0)mux.stop();
            mux.release();
            try(var reader=new java.io.BufferedReader(new java.io.FileReader("/proc/self/status"))){
                reader.lines().filter(line->line.startsWith("VmHWM:")).forEach(System.out::println);
            }
        }
    }
}
