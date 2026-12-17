package dev.asl.codec;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.media.*;
import android.view.Surface;
import java.time.Duration;

public final class PoolReader implements AutoCloseable {
    private final ImageReader reader;
    private ImageReader discard;
    private ImageWriter writer;
    private boolean disabled;
    private int moved, acquired, returned;

    public PoolReader(int w,int h,int capacity) {
        reader=ImageReader.newInstance(w,h,ImageFormat.PRIVATE,capacity,HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
    }

    public Surface surface() { return reader.getSurface(); }

    public static final class Frame implements AutoCloseable {
        final Image image;
        final HardwareBuffer buffer;
        Frame(Image im) { image=im; buffer=im.getHardwareBuffer(); }
        public void close() {
            if(buffer!=null) buffer.close();
            image.close();
        }
    }

    public Frame acquire(long pts) throws Exception {
        Image im=reader.acquireNextImage();
        if(im==null) return null;
        boolean ok=false;
        try (var fence=im.getFence()) {
            if(fence.isValid()&&!fence.await(Duration.ofSeconds(2))) throw new IllegalStateException("acquire fence");
            Rect crop=im.getCropRect();
            if(im.getTimestamp()/1000!=pts || crop.left!=0 || crop.top!=0 ||
                crop.right!=reader.getWidth() || crop.bottom!=reader.getHeight())
                throw new IllegalStateException("unexpected decode geometry or timestamp");
            Frame frame=new Frame(im);
            ok=true;
            acquired++;
            return frame;
        } finally { if(!ok) im.close(); }
    }

    public void release(Frame f,boolean retire) {
        try {
            if(!retire || disabled) return;
            // The last registered consumer has released this frame.
            if(writer==null) {
                discard=ImageReader.newInstance(reader.getWidth(),reader.getHeight(),ImageFormat.PRIVATE,2,
                        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
                writer=ImageWriter.newInstance(discard.getSurface(),2);
            }
            long id=f.buffer.getId();
            writer.queueInputImage(f.image);
            try(Image out=discard.acquireNextImage();HardwareBuffer h=out==null ? null : out.getHardwareBuffer()) {
                if(h==null || h.getId()!=id) throw new IllegalStateException("buffer identity");
                moved++;
            }
        } catch(RuntimeException e) {
            disabled=true;
            android.util.Log.w("ASLPool","retirement disabled",e);
        } finally { f.close(); returned++; }
    }

    public void close() {
        if(writer!=null) writer.close();
        if(discard!=null) discard.close();
        reader.close();
        android.util.Log.i("ASLPool","acquired="+acquired+" returned="+returned+" moved="+moved);
    }
}