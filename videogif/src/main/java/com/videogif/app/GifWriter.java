package com.videogif.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Streaming GIF89a writer, with a bounded RGB palette and LZW dictionary. */
final class GifWriter implements Closeable {
    private final OutputStream out;
    private final int width, height, bits, rb, gb, bb, clear, end;
    private final int[] keys = new int[8192], values = new int[8192];
    private boolean finished;

    GifWriter(OutputStream out, int w, int h, int colors, int repeats) throws IOException {
        this.out = out;
        width = w; height = h;
        bits = colors == 32 ? 5 : colors == 64 ? 6 : colors == 128 ? 7 : 8;
        rb = bits >= 7 ? 3 : 2;
        gb = bits == 8 ? 3 : 2;
        bb = bits - rb - gb;
        clear = 1 << bits; end = clear + 1;
        ascii("GIF89a"); word(w); word(h);
        out.write(0x80 | 0x70 | (bits - 1)); out.write(0); out.write(0);
        for (int i=0; i<clear; i++) {
            out.write(((i >> (gb+bb)) & ((1<<rb)-1)) * 255 / ((1<<rb)-1));
            out.write(((i >> bb) & ((1<<gb)-1)) * 255 / ((1<<gb)-1));
            out.write((i & ((1<<bb)-1)) * 255 / ((1<<bb)-1));
        }
        if (repeats != 1) {
            out.write(0x21); out.write(0xff); out.write(11); ascii("NETSCAPE2.0");
            out.write(3); out.write(1); word(repeats == 0 ? 0 : repeats-1); out.write(0);
        }
    }
    private void ascii(String s) throws IOException { out.write(s.getBytes(StandardCharsets.US_ASCII)); }
    private void word(int v) throws IOException { out.write(v & 255); out.write((v>>8)&255); }
    private int index(int p) {
        int r = (((p>>16)&255)*((1<<rb)-1)+127)/255;
        int g = (((p>>8)&255)*((1<<gb)-1)+127)/255;
        int b = ((p&255)*((1<<bb)-1)+127)/255;
        return (r<<(gb+bb)) | (g<<bb) | b;
    }
    void frame(int[] pixels, int delayCs) throws IOException {
        if (finished || pixels.length != width*height) throw new IOException("Invalid frame");
        out.write(0x21); out.write(0xf9); out.write(4); out.write(4);
        word(Math.max(2, Math.min(65535,delayCs))); out.write(0); out.write(0);
        out.write(0x2c); word(0); word(0); word(width); word(height); out.write(0);
        out.write(bits);
        Arrays.fill(keys,0);
        Bits stream = new Bits();
        int next=end+1, codeBits=bits+1;
        stream.code(clear,codeBits);
        int prefix=index(pixels[0]);
        for(int i=1;i<pixels.length;i++) {
            int c=index(pixels[i]), key=((prefix<<8)|c)+1;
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
