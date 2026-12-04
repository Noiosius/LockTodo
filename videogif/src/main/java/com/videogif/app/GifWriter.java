package com.videogif.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Streaming GIF89a writer, with a bounded RGB palette and LZW dictionary. */
final class GifWriter implements Closeable {
    private final OutputStream out;
    private final int width, height, bits, clear, end;
    private final int[] keys = new int[8192], values = new int[8192];
    private boolean finished;

    GifWriter(OutputStream out, int w, int h, int colors, int repeats) throws IOException {
        this.out = out;
        width = w; height = h;
        bits = colors == 32 ? 5 : colors == 64 ? 6 : colors == 128 ? 7 : 8;
        clear = 1 << bits; end = clear + 1;
        ascii("GIF89a"); word(w); word(h);
        out.write(0x70); out.write(0); out.write(0);
        if (repeats != 1) {
            out.write(0x21); out.write(0xff); out.write(11); ascii("NETSCAPE2.0");
            out.write(3); out.write(1); word(repeats == 0 ? 0 : repeats-1); out.write(0);
        }
    }
    private void ascii(String s) throws IOException { out.write(s.getBytes(StandardCharsets.US_ASCII)); }
    private void word(int v) throws IOException { out.write(v & 255); out.write((v>>8)&255); }

    // Build a fresh, image-adaptive palette for each frame. Retain exact RGB
    // colors when they fit; otherwise use population-weighted median cut.
    private static int bin(int r,int g,int b){return ((r>>3)<<10)|((g>>3)<<5)|(b>>3);}
    private static int channel(int key,int axis){return (key>>(10-5*axis))&31;}
    private static int clip(int x){return Math.min(255,Math.max(0,x));}
    private static final class Box {
        int lo,hi,axis,pop; long priority;
        Box(int lo,int hi,int[] order,int[] counts){
            this.lo=lo;this.hi=hi;
            int[] mn={32,32,32},mx={-1,-1,-1};
            long[] sum=new long[3],sq=new long[3];
            for(int i=lo;i<hi;i++){
                int k=order[i],n=counts[k];pop+=n;
                for(int a=0;a<3;a++){int v=channel(k,a);mn[a]=Math.min(mn[a],v);mx[a]=Math.max(mx[a],v);sum[a]+=(long)v*n;sq[a]+=(long)v*v*n;}
            }
            if(hi-lo<2)return;
            for(int a=0;a<3;a++){
                if(mx[a]==mn[a])continue;
                long score=(sq[a]-sum[a]*sum[a]/pop)*(a==1?3:a==0?2:1);
                if(score>priority){priority=score;axis=a;}
            }
        }
    }
    private int[] palette(int[] pixels){
        LinkedHashSet<Integer> exact=new LinkedHashSet<>();
        for(int p:pixels){exact.add(p&0xffffff);if(exact.size()>clear)break;}
        int[] result=new int[clear];
        if(exact.size()<=clear){int n=0;for(int c:exact)result[n++]=c;Arrays.fill(result,n,clear,result[0]);return result;}
        int[] count=new int[32768],rs=new int[32768],gs=new int[32768],bs=new int[32768];
        for(int p:pixels){int r=(p>>16)&255,g=(p>>8)&255,b=p&255,k=bin(r,g,b);count[k]++;rs[k]+=r;gs[k]+=g;bs[k]+=b;}
        int[] order=new int[32768],tmp=new int[32768];int n=0;
        for(int k=0;k<count.length;k++)if(count[k]>0)order[n++]=k;
        PriorityQueue<Box> queue=new PriorityQueue<>((a,b)->Long.compare(b.priority,a.priority));
        queue.add(new Box(0,n,order,count));
        while(queue.size()<clear){
            Box q=queue.poll();if(q==null)break;
            if(q.priority<=0||q.hi-q.lo<2){queue.add(q);break;}
            int[] starts=new int[32];for(int i=q.lo;i<q.hi;i++)starts[channel(order[i],q.axis)]++;
            int offset=q.lo;for(int i=0;i<32;i++){int v=starts[i];starts[i]=offset;offset+=v;}
            for(int i=q.lo;i<q.hi;i++){int k=order[i];tmp[starts[channel(k,q.axis)]++]=k;}
            System.arraycopy(tmp,q.lo,order,q.lo,q.hi-q.lo);
            int mid=q.lo,pop=0;while(mid<q.hi-1&&pop<q.pop/2){pop+=count[order[mid++]];}
            mid=Math.max(q.lo+1,Math.min(q.hi-1,mid));
            queue.add(new Box(q.lo,mid,order,count));queue.add(new Box(mid,q.hi,order,count));
        }
        int pos=0;
        for(Box q:queue){long r=0,g=0,b=0,c=0;for(int i=q.lo;i<q.hi;i++){int k=order[i];r+=rs[k];g+=gs[k];b+=bs[k];c+=count[k];}
            result[pos++]=((int)((r+c/2)/c)<<16)|((int)((g+c/2)/c)<<8)|(int)((b+c/2)/c);}
        Arrays.fill(result,pos,clear,result[0]);return result;
    }
    private int nearest(int r,int g,int b,int[] pal,int[] cache){
        int k=bin(r,g,b),found=cache[k];if(found>=0)return found;
        // Search around the cell center so the lookup is deterministic.
        r=((k>>10)&31)*8+4;g=((k>>5)&31)*8+4;b=(k&31)*8+4;
        int best=Integer.MAX_VALUE,idx=0;
        for(int i=0;i<pal.length;i++){int p=pal[i],dr=r-((p>>16)&255),dg=g-((p>>8)&255),db=b-(p&255);
            int d=2*dr*dr+3*dg*dg+db*db;if(d<best){best=d;idx=i;}}
        cache[k]=idx;return idx;
    }
    private byte[] quantize(int[] pixels,int[] pal){
        byte[] indices=new byte[pixels.length];
        Map<Integer,Integer> exact=new HashMap<>();for(int i=0;i<pal.length;i++)exact.putIfAbsent(pal[i],i);
        boolean all=true;for(int p:pixels)if(!exact.containsKey(p&0xffffff)){all=false;break;}
        if(all){for(int i=0;i<pixels.length;i++)indices[i]=(byte)(int)exact.get(pixels[i]&0xffffff);return indices;}
        int[] cache=new int[32768];Arrays.fill(cache,-1);
        int[][] current=new int[3][width+2],next=new int[3][width+2];
        for(int y=0;y<height;y++){
            int step=(y&1)==0?1:-1,start=step==1?0:width-1,stop=step==1?width:-1;
            for(int x=start;x!=stop;x+=step){
                int i=y*width+x,p=pixels[i],j=x+1;
                int r=clip(((p>>16)&255)+current[0][j]/16),g=clip(((p>>8)&255)+current[1][j]/16),b=clip((p&255)+current[2][j]/16);
                int idx=nearest(r,g,b,pal,cache),v=pal[idx];indices[i]=(byte)idx;
                diffuse(current[0],next[0],j,step,r-((v>>16)&255));
                diffuse(current[1],next[1],j,step,g-((v>>8)&255));
                diffuse(current[2],next[2],j,step,b-(v&255));
            }
            int[][] swap=current;current=next;next=swap;for(int[] row:next)Arrays.fill(row,0);
        }
        return indices;
    }
    private static void diffuse(int[] current,int[] next,int j,int step,int error){
        current[j+step]+=7*error;next[j-step]+=3*error;next[j]+=5*error;next[j+step]+=error;
    }
    void frame(int[] pixels, int delayCs) throws IOException {
        if (finished || pixels.length != width*height) throw new IOException("Invalid frame");
        int[] pal=palette(pixels); byte[] indices=quantize(pixels,pal);
        out.write(0x21); out.write(0xf9); out.write(4); out.write(4);
        word(Math.max(2, Math.min(65535,delayCs))); out.write(0); out.write(0);
        out.write(0x2c); word(0); word(0); word(width); word(height); out.write(0x80 | (bits-1));
        for(int p:pal){out.write((p>>16)&255);out.write((p>>8)&255);out.write(p&255);}
        out.write(bits);
        Arrays.fill(keys,0);
        Bits stream = new Bits();
        int next=end+1, codeBits=bits+1;
        stream.code(clear,codeBits);
        int prefix=indices[0]&255;
        for(int i=1;i<pixels.length;i++) {
            int c=indices[i]&255, key=((prefix<<8)|c)+1;
            int slot=(key*0x9e3779b9)>>>19;
            while(keys[slot]!=0 && keys[slot]!=key) slot=(slot+1)&8191;
            if(keys[slot]==key) { prefix=values[slot]; continue; }
            stream.code(prefix,codeBits);
            if (next==(1<<codeBits) && codeBits<12) codeBits++;
            if(next<4096) { keys[slot]=key; values[slot]=next++; }
            else {
                stream.code(clear,codeBits);
                Arrays.fill(keys,0); next=end+1; codeBits=bits+1;
            }
            prefix=c;
        }
        stream.code(prefix,codeBits);
        if(next==(1<<codeBits) && codeBits<12) codeBits++;
        stream.code(end,codeBits);
        stream.finish();
    }
    private final class Bits {
        private final byte[] block=new byte[255];
        private int size, accumulator, pending;
        void code(int v,int n) throws IOException {
            accumulator |= v<<pending; pending+=n;
            while(pending>=8) {
                put(accumulator & 255); accumulator>>>=8; pending-=8;
            }
        }
        void put(int v) throws IOException {
            block[size++]=(byte)v;
            if(size==255) flush();
        }
        void flush() throws IOException { if(size>0){out.write(size);out.write(block,0,size);size=0;} }
        void finish() throws IOException {if(pending>0)put(accumulator&255);flush();out.write(0);}
    }
    @Override public void close() throws IOException {
        if(!finished){finished=true;out.write(0x3b);out.flush();}
        out.close();
    }
}
