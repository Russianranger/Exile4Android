package io.github.russianranger.exile4android;

import java.io.*;
import java.util.Arrays;

/**
 * Unpacks Deflate and Deflate64, the two kinds that ZIP files are made of. Windows uses the second one as soon as a ZIP
 * becomes larger than 2 GB, and Java does not know it. This can also begin at a block in the middle, so that a game archive
 * of 40 GB does not have to start anew after an interruption.
 */
final class Inflate {
    interface Source {
        /** Fills a part of the array, like InputStream. Returns how much, or -1 at the end. */
        int read(byte[] into,int from,int count)throws IOException;
    }
    interface Sink {
        void write(byte[] data,int from,int count)throws IOException;
        /**
         * A block begins here, and everything before it is written.
         *
         * @param bit how many bits of the source came before it
         * @param size how many bytes of the output came before it
         */
        void block(long bit,long size)throws IOException;
    }
    /** How far back Deflate64 can reach. Deflate only uses half of it. */
    static final int WINDOW=1<<16;

    /** What a code means: the lowest 8 bits are its length, the next 8 the kind, and the rest is the value. */
    private static final int LITERAL=0,END=1<<8,BAD=2<<8,COPY=64<<8,MORE=128<<8;
    private static final int ROOT=10,NEAR=9;
    private static final byte[] ORDER={16,17,18,0,8,7,9,6,10,5,11,4,12,3,13,2,14,1,15};
    private static final int[] LENGTH={3,4,5,6,7,8,9,10,11,13,15,17,19,23,27,31,35,43,51,59,67,83,99,115,131,163,195,227,258};
    private static final int[] LENGTH_BITS={0,0,0,0,0,0,0,0,1,1,1,1,2,2,2,2,3,3,3,3,4,4,4,4,5,5,5,5,0};
    private static final int[] DISTANCE={1,2,3,4,5,7,9,13,17,25,33,49,65,97,129,193,257,385,513,769,1025,1537,2049,3073,4097,6145,8193,12289,16385,24577,32769,49153};

    private Source source;
    private boolean wide;
    /** After so many bytes of output the next block is reported. */
    long step=64<<20;
    /** The first 8 bytes are the last ones of what was here before, because they can still be in the bits. */
    private final byte[] in=new byte[8+(1<<18)];
    private int at,end;
    /** How many bytes of the source came before the first one in the array. */
    private long passed;
    /** The next bits, beginning with the lowest. Below 0 of them the source has ended too early. */
    private long hold;
    private int have;
    private boolean dry;

    /** What was unpacked last, with the window before it. */
    private final byte[] out=new byte[WINDOW+(1<<20)];
    private int pos,written;
    private long size;

    private final int[] codes=new int[1<<15],distances=new int[1<<15];
    private final byte[] lengths=new byte[320];

    /**
     * Prepares for the data of another file, because the arrays are worth keeping.
     *
     * @param wide whether this is Deflate64
     * @param window the output before the place to begin at, as much as there is up to {@link #WINDOW}
     * @param size how many bytes of output came before in all
     * @param bit how many bits of the source's first byte belong to what came before
     */
    void begin(Source source,boolean wide,byte[] window,long size,int bit)throws IOException {
        this.source=source;this.wide=wide;this.size=size;
        at=end=8;passed=-8;hold=0;have=0;dry=false;
        System.arraycopy(window,0,out,0,window.length);
        pos=written=window.length;
        if(bit>0){need(bit);take(bit);}
    }
    void begin(Source source,boolean wide)throws IOException {begin(source,wide,new byte[0],0,0);}

    static IOException damaged(){return new IOException("Damaged ZIP data");}

    /** Returns how many bytes the output has in all. */
    long run(Sink sink)throws IOException {
        long reported=size;
        for(boolean last=false;!last;){
            if(size+pos-written-reported>=step){
                flush(sink);
                reported=size;
                sink.block((passed+at)*8-have,size);
            }
            need(3);
            last=take(1)==1;
            int kind=take(2);
            if(kind==0)stored(sink);
            else{
                if(kind==1)fixed();else if(kind==2)dynamic();else throw damaged();
                block(sink);
            }
        }
        flush(sink);
        return size;
    }
    private void flush(Sink sink)throws IOException {
        if(pos>written){sink.write(out,written,pos-written);size+=pos-written;}
        int keep=Math.min(pos,WINDOW);
        System.arraycopy(out,pos-keep,out,0,keep);
        pos=written=keep;
    }

    /** Gets the next part of the source. The array then begins with the last 8 bytes that were in it. */
    private boolean more()throws IOException {
        if(dry)return false;
        System.arraycopy(in,end-8,in,0,8);
        passed+=end-8;
        at=end=8;
        int count=source.read(in,8,in.length-8);
        if(count<=0){dry=true;return false;}
        end+=count;
        return true;
    }
    /** Sees to it that there are this many bits, at most 32. */
    private void need(int bits)throws IOException {
        while(have<bits){
            if(at==end&&!more())throw new EOFException("The ZIP data ends too early");
            hold|=(in[at++]&255L)<<have;have+=8;
        }
    }
    private int take(int bits){
        int value=(int)(hold&(1L<<bits)-1);
        hold>>>=bits;have-=bits;
        return value;
    }

    private void stored(Sink sink)throws IOException {
        take(have&7);
        need(32);
        int count=take(16);
        if(count!=(take(16)^0xffff))throw damaged();
        // What is left of the bits are whole bytes, and they are still in the array.
        at-=have/8;hold=0;have=0;
        while(count>0){
            if(at==end&&!more())throw new EOFException("The ZIP data ends too early");
            if(pos==out.length)flush(sink);
            int part=Math.min(count,Math.min(end-at,out.length-pos));
            System.arraycopy(in,at,out,pos,part);
            at+=part;pos+=part;count-=part;
        }
    }

    private void fixed()throws IOException {
        Arrays.fill(lengths,0,144,(byte)8);Arrays.fill(lengths,144,256,(byte)9);
        Arrays.fill(lengths,256,280,(byte)7);Arrays.fill(lengths,280,288,(byte)8);
        table(codes,ROOT,0,288,1);
        Arrays.fill(lengths,0,32,(byte)5);
        table(distances,NEAR,0,32,2);
    }
    private void dynamic()throws IOException {
        need(14);
        int many=take(5)+257,far=take(5)+1,count=take(4)+4;
        if(many>286||far>(wide?32:30))throw damaged();
        Arrays.fill(lengths,0,19,(byte)0);
        for(int i=0;i<count;i++){need(3);lengths[ORDER[i]]=(byte)take(3);}
        table(codes,7,0,19,0);
        for(int i=0;i<many+far;){
            // At the very end of the data there may be fewer bits than this table looks at.
            while(have<14&&(at<end||more())){hold|=(in[at++]&255L)<<have;have+=8;}
            int code=codes[(int)hold&127];
            if((code&0xff00)!=LITERAL)throw damaged();
            take(code&255);
            int value=code>>>16,times=1;
            byte length=0;
            if(value<16)length=(byte)value;
            else if(value==16){
                if(i==0)throw damaged();
                length=lengths[i-1];times=3+take(2);
            }else times=value==17?3+take(3):11+take(7);
            if(have<0)throw new EOFException("The ZIP data ends too early");
            if(i+times>many+far)throw damaged();
            for(;times>0;times--)lengths[i++]=length;
        }
        // Without an end the block would never stop.
        if(lengths[256]==0)throw damaged();
        table(distances,NEAR,many,far,2);
        table(codes,ROOT,0,many,1);
    }

    /**
     * Fills a table from the lengths of its codes. The next bits of the source are the place to look at. Codes with more
     * bits than the first level go on in a second one behind it.
     *
     * @param type 0 for the lengths themselves, 1 for letters and lengths of copies, 2 for distances
     */
    private void table(int[] table,int root,int from,int count,int type)throws IOException {
        int[] many=new int[16],next=new int[16];
        for(int i=0;i<count;i++)many[lengths[from+i]]++;
        many[0]=0;
        int left=1,longest=0;
        for(int n=1,code=0;n<16;n++){
            next[n]=code=code+many[n-1]<<1;
            left=(left<<1)-many[n];
            if(left<0)throw damaged();
            if(many[n]>0)longest=n;
        }
        // As in zlib: only a single code of one bit, or none at all, may leave room.
        if(left>0&&(type==0||longest>1))throw damaged();
        int mask=(1<<root)-1,free=mask+1;
        Arrays.fill(table,0,free,BAD);
        if(longest>root){
            // How large the second level has to be behind each of its beginnings.
            int[] first=next.clone();
            for(int i=0;i<count;i++){
                int n=lengths[from+i];
                if(n==0)continue;
                int code=Integer.reverse(first[n]++)>>>32-n;
                if(n>root)table[code&mask]=Math.max(table[code&mask]&0xff,n)|MORE;
            }
            for(int i=0;i<=mask;i++)if((table[i]&MORE)!=0){
                int bits=(table[i]&0xff)-root;
                // Each beginning keeps its own number of further bits, where the length of a code would be.
                table[i]=free<<16|MORE|bits;
                Arrays.fill(table,free,free+(1<<bits),BAD);
                free+=1<<bits;
            }
        }
        for(int i=0;i<count;i++){
            int n=lengths[from+i];
            if(n==0)continue;
            int code=Integer.reverse(next[n]++)>>>32-n,meaning=meaning(type,i);
            if(n<=root)for(;code<=mask;code+=1<<n)table[code]=meaning|n;
            else{
                int link=table[code&mask],start=link>>>16,room=1<<(link&0xff);
                for(code>>>=root;code<room;code+=1<<n-root)table[start+code]=meaning|n-root;
            }
        }
    }
    private int meaning(int type,int symbol){
        if(type==0||type==1&&symbol<256)return symbol<<16|LITERAL;
        if(type==1){
            if(symbol==256)return END;
            if(symbol>285)return BAD;
            // The longest copy is where the two kinds differ.
            if(symbol==285&&wide)return 3<<16|COPY|16<<8;
            return LENGTH[symbol-257]<<16|COPY|LENGTH_BITS[symbol-257]<<8;
        }
        if(symbol>(wide?31:29))return BAD;
        return DISTANCE[symbol]<<16|COPY|(symbol<4?0:symbol/2-1)<<8;
    }

    /** One block of codes. The fields are in local variables here, because that is faster. */
    private void block(Sink sink)throws IOException {
        final byte[] in=this.in,out=this.out;
        final int[] codes=this.codes,distances=this.distances;
        final int most=(1<<ROOT)-1,close=(1<<NEAR)-1;
        long hold=this.hold;
        int have=this.have,at=this.at,pos=this.pos;
        while(true){
            if(have<32){
                if(end-at>=4){
                    hold|=(in[at]&255|(in[at+1]&255)<<8|(in[at+2]&255)<<16|(in[at+3]&255L)<<24)<<have;
                    at+=4;have+=32;
                }else{
                    this.hold=hold;this.have=have;this.at=at;
                    last();
                    hold=this.hold;have=this.have;at=this.at;
                }
            }
            int code=codes[(int)hold&most];
            if((code&MORE)!=0){
                hold>>>=ROOT;have-=ROOT;
                code=codes[(code>>>16)+((int)hold&(1<<(code&0xff))-1)];
            }
            hold>>>=code&0xff;have-=code&0xff;
            if((code&0xff00)==LITERAL){
                if(have<0)break;
                if(pos==out.length){this.pos=pos;flush(sink);pos=this.pos;}
                out[pos++]=(byte)(code>>>16);
                continue;
            }
            if((code&COPY)==0){
                if((code&0xff00)!=END)throw have<0?new EOFException("The ZIP data ends too early"):damaged();
                if(have<0)break;
                this.hold=hold;this.have=have;this.at=at;this.pos=pos;
                return;
            }
            int bits=code>>>8&31,count=(code>>>16)+((int)hold&(1<<bits)-1);
            hold>>>=bits;have-=bits;
            if(have<32){
                if(end-at>=4&&have>=0){
                    hold|=(in[at]&255|(in[at+1]&255)<<8|(in[at+2]&255)<<16|(in[at+3]&255L)<<24)<<have;
                    at+=4;have+=32;
                }else{
                    if(have<0)break;
                    this.hold=hold;this.have=have;this.at=at;
                    last();
                    hold=this.hold;have=this.have;at=this.at;
                }
            }
            code=distances[(int)hold&close];
            if((code&MORE)!=0){
                hold>>>=NEAR;have-=NEAR;
                code=distances[(code>>>16)+((int)hold&(1<<(code&0xff))-1)];
            }
            hold>>>=code&0xff;have-=code&0xff;
            if((code&COPY)==0)throw have<0?new EOFException("The ZIP data ends too early"):damaged();
            bits=code>>>8&31;
            int back=(code>>>16)+((int)hold&(1<<bits)-1);
            hold>>>=bits;have-=bits;
            if(have<0)break;
            if(back>pos)throw damaged();
            if(pos+count>out.length){this.pos=pos;flush(sink);pos=this.pos;if(back>pos)throw damaged();}
            int from=pos-back;
            if(count<=32)for(int stop=pos+count;pos<stop;)out[pos++]=out[from++];
            // If the copy reaches into itself, each round doubles what can be copied at once.
            else while(count>0){
                int part=Math.min(count,pos-from);
                System.arraycopy(out,from,out,pos,part);
                pos+=part;count-=part;
            }
        }
        throw new EOFException("The ZIP data ends too early");
    }
    /** The last few bytes of the array or of the source. Missing ones count as zeros, and then there are less than 0 bits soon. */
    private void last()throws IOException {
        while(have<=56&&(at<end||more())){hold|=(in[at++]&255L)<<have;have+=8;}
    }
}
