package io.github.russianranger.exile4android;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/**
 * The app's own unpacking of Deflate and Deflate64, against data that uses every code of both, against Java's own for the
 * first kind, and against damaged and cut data.
 */
public final class InflateTest {
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static final Random random=new Random(29);

    /** Writes a stream of random blocks and knows what comes out of it. */
    private static final class Writer {
        final boolean wide;
        final ByteArrayOutputStream packed=new ByteArrayOutputStream();
        byte[] plain=new byte[1<<16];
        int size;
        private long bits;
        private int have;
        Writer(boolean wide){this.wide=wide;}
        void bits(long value,int count){
            bits|=value<<have;have+=count;
            while(have>=8){packed.write((int)bits);bits>>>=8;have-=8;}
        }
        void code(int[] codes,byte[] lengths,int symbol){
            check(lengths[symbol]>0,"no code");
            bits(Integer.reverse(codes[symbol])>>>32-lengths[symbol],lengths[symbol]);
        }
        private void room(int count){while(size+count>plain.length)plain=Arrays.copyOf(plain,plain.length*2);}
        void literal(int value){room(1);plain[size++]=(byte)value;}
        void copy(int length,int distance){room(length);for(int i=0;i<length;i++,size++)plain[size]=plain[size-distance];}

        /** @param kind 0 stored, 1 with the fixed codes, 2 with codes of its own */
        void block(boolean last,int kind,int count){
            bits(last?1:0,1);bits(kind,2);
            if(kind==0){
                if(have>0)bits(0,8-have);
                count=Math.min(count,65535);
                bits(count,16);bits(~count&0xffff,16);
                for(int i=0;i<count;i++){int value=random.nextInt(256);literal(value);bits(value,8);}
                return;
            }
            // What is in it comes first, because the codes have to fit it.
            int[][] all=new int[count][];
            boolean plenty=random.nextInt(4)==0;
            for(int i=0,at=size;i<count;i++){
                if(at==0||random.nextInt(3)==0&&!plenty){all[i]=new int[]{random.nextInt(plenty?4:256)};at++;continue;}
                int symbol=random.nextInt(29),far=random.nextInt(wide?32:30);
                while(DISTANCE[far]>at)far=random.nextInt(far+1);
                int bits=symbol==28?wide?16:0:LENGTH_BITS[symbol],base=symbol==28&&wide?3:LENGTH[symbol];
                int extra=random.nextInt(3)==0?(1<<bits)-1:random.nextInt(1<<bits);
                // Very long copies are rare. Otherwise there is nothing else in the end.
                if(bits==16&&random.nextInt(8)>0)extra&=1023;
                int more=far<4?0:far/2-1,rest=Math.min(at-DISTANCE[far],(1<<more)-1);
                int step=random.nextInt(3)==0?rest:random.nextInt(rest+1);
                all[i]=new int[]{257+symbol,bits,extra,far,more,step,base+extra,DISTANCE[far]+step};
                at+=base+extra;
            }
            byte[] first=new byte[288],second=new byte[32];
            if(kind==1){
                for(int i=0;i<288;i++)first[i]=(byte)(i<144?8:i<256?9:i<280?7:8);
                Arrays.fill(second,(byte)5);
            }else{
                TreeSet<Integer> letters=new TreeSet<>(),distances=new TreeSet<>();
                letters.add(256);
                for(int[] one:all){letters.add(one[0]);if(one.length>1)distances.add(one[3]);}
                // Codes that nothing uses are allowed too, and one alone has a single bit.
                for(int i=random.nextInt(40);i>0;i--)letters.add(random.nextInt(286));
                if(letters.size()<2)letters.add(7);
                for(int i=random.nextInt(6);i>0;i--)distances.add(random.nextInt(wide?32:30));
                lengths(first,letters,15);lengths(second,distances,15);
                header(first,second);
            }
            int[] a=codes(first),b=codes(second);
            for(int[] one:all){
                code(a,first,one[0]);
                if(one.length==1){literal(one[0]);continue;}
                bits(one[2],one[1]);code(b,second,one[3]);bits(one[5],one[4]);
                copy(one[6],one[7]);
            }
            code(a,first,256);
        }
        private void header(byte[] first,byte[] second){
            int many=286,far=wide?32:30;
            while(many>257&&first[many-1]==0)many--;
            while(far>1&&second[far-1]==0)far--;
            byte[] both=Arrays.copyOf(first,many+far);
            System.arraycopy(second,0,both,many,far);
            // Repeats can begin in one of the two tables and end in the other.
            List<int[]> parts=new ArrayList<>();
            for(int i=0;i<both.length;){
                int run=1;
                while(i+run<both.length&&both[i+run]==both[i])run++;
                if(both[i]==0&&run>=3&&random.nextInt(8)>0){
                    int n=Math.min(run,138);
                    parts.add(n<11?new int[]{17,n-3,3}:new int[]{18,n-11,7});i+=n;
                }else if(i>0&&both[i]==both[i-1]&&run>=3){
                    int n=3+random.nextInt(Math.min(run,6)-2);
                    parts.add(new int[]{16,n-3,2});i+=n;
                }else parts.add(new int[]{both[i++],0,0});
            }
            TreeSet<Integer> used=new TreeSet<>();
            for(int[] one:parts)used.add(one[0]);
            for(int i=0;used.size()<2;i++)used.add(i);
            byte[] small=new byte[19];
            lengths(small,used,7);
            int[] order={16,17,18,0,8,7,9,6,10,5,11,4,12,3,13,2,14,1,15};
            int count=19;
            while(count>4&&small[order[count-1]]==0)count--;
            bits(many-257,5);bits(far-1,5);bits(count-4,4);
            for(int i=0;i<count;i++)bits(small[order[i]],3);
            int[] codes=codes(small);
            for(int[] one:parts){code(codes,small,one[0]);bits(one[1],one[2]);}
        }
        /** Random lengths that use up all codes, as every packer has to make them. A single one has a single bit. */
        private static void lengths(byte[] into,SortedSet<Integer> symbols,int longest){
            if(symbols.isEmpty())return;
            List<Integer> leaves=new ArrayList<>(List.of(symbols.size()==1?1:0));
            boolean deep=random.nextBoolean();
            while(leaves.size()<symbols.size()){
                int i=deep?leaves.size()-1-random.nextInt(Math.min(2,leaves.size())):random.nextInt(leaves.size());
                while(leaves.get(i)>=longest)i=random.nextInt(leaves.size());
                int n=leaves.remove(i)+1;
                leaves.add(n);leaves.add(n);
            }
            Collections.shuffle(leaves,random);
            int i=0;
            for(int symbol:symbols)into[symbol]=(byte)(int)leaves.get(i++);
        }
        private static int[] codes(byte[] lengths){
            int[] codes=new int[lengths.length];
            for(int n=1,code=0;n<16;n++,code<<=1)for(int i=0;i<lengths.length;i++)if(lengths[i]==n)codes[i]=code++;
            return codes;
        }
        byte[] done(){if(have>0)bits(0,8-have);return packed.toByteArray();}
        byte[] plain(){return Arrays.copyOf(plain,size);}
    }
    private static final int[] LENGTH={3,4,5,6,7,8,9,10,11,13,15,17,19,23,27,31,35,43,51,59,67,83,99,115,131,163,195,227,258};
    private static final int[] LENGTH_BITS={0,0,0,0,0,0,0,0,1,1,1,1,2,2,2,2,3,3,3,3,4,4,4,4,5,5,5,5,0};
    private static final int[] DISTANCE=new int[32];
    static{for(int i=0,at=1;i<32;i++){DISTANCE[i]=at;at+=1<<(i<4?0:i/2-1);}}

    /** Gives the data in pieces of random size, from this byte on. */
    private static Inflate.Source source(byte[] packed,long from){
        int[] at={(int)from};
        int piece=random.nextInt(3)==0?1+random.nextInt(9):1<<18;
        return (into,where,count)->{
            if(at[0]>=packed.length)return -1;
            int n=Math.min(Math.min(count,packed.length-at[0]),1+random.nextInt(piece));
            System.arraycopy(packed,at[0],into,where,n);at[0]+=n;return n;
        };
    }
    private static final class Keep extends ByteArrayOutputStream implements Inflate.Sink {
        final List<long[]> blocks=new ArrayList<>();
        public void block(long bit,long size){blocks.add(new long[]{bit,size});}
    }
    /** One for everything, as in the app. Nothing of the last file may be left in it, also when that was damaged. */
    private static final Inflate all=new Inflate();
    private static byte[] unpack(byte[] packed,boolean wide,long step,List<long[]> blocks)throws IOException {
        Keep out=new Keep();
        all.step=step;
        all.begin(source(packed,0),wide);
        long size=all.run(out);
        check(size==out.size(),"size "+size+", but "+out.size());
        for(long[] one:out.blocks)check(one[1]<=size,"a block behind the end");
        blocks.addAll(out.blocks);
        return out.toByteArray();
    }
    /** Every reported block has to be a place to begin at, with nothing but the output before it. */
    private static void resume(byte[] packed,boolean wide,byte[] plain,List<long[]> blocks)throws IOException {
        for(long[] one:blocks){
            byte[] window=Arrays.copyOfRange(plain,(int)Math.max(0,one[1]-Inflate.WINDOW),(int)one[1]);
            Keep rest=new Keep();
            all.begin(source(packed,one[0]>>3),wide,window,one[1],(int)(one[0]&7));
            long size=all.run(rest);
            check(size==plain.length&&Arrays.equals(rest.toByteArray(),Arrays.copyOfRange(plain,(int)one[1],plain.length)),"goes on wrongly at "+one[1]);
        }
    }
    /** What Java makes of it, or null if it refuses the data or needs more. */
    private static byte[] java(byte[] packed)throws IOException {
        Inflater java=new Inflater(true);
        java.setInput(packed);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] part=new byte[1<<16];
        try{
            while(!java.finished()){
                int n=java.inflate(part);
                if(n==0&&!java.finished())return null;
                out.write(part,0,n);
            }
            return out.toByteArray();
        }catch(DataFormatException e){return null;}finally{java.end();}
    }
    private static byte[] deflate(byte[] plain,int level,int strategy,boolean flushes){
        Deflater java=new Deflater(level,true);
        java.setStrategy(strategy);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] part=new byte[1<<16];
        for(int at=0;at<plain.length||at==0;){
            int n=Math.min(plain.length-at,flushes?1+random.nextInt(50000):plain.length);
            java.setInput(plain,at,n);at+=Math.max(n,1);
            if(at>=plain.length)java.finish();
            // After a change of the strategy it can give nothing although it still has something to do.
            for(int got=1;at>=plain.length?!java.finished():got>0||!java.needsInput();)out.write(part,0,got=java.deflate(part,0,part.length,flushes?Deflater.SYNC_FLUSH:Deflater.NO_FLUSH));
        }
        java.end();
        return out.toByteArray();
    }

    public static void main(String[] args)throws Exception {
        int streams=0,resumed=0,longest=0;
        for(boolean wide:new boolean[]{false,true})for(int i=0;i<700;i++){
            Writer writer=new Writer(wide);
            for(int blocks=1+random.nextInt(8);blocks>0;blocks--)writer.block(blocks==1,random.nextInt(3),random.nextInt(i%50==0?60000:random.nextInt(4)==0?1:2000));
            byte[] packed=writer.done(),plain=writer.plain();
            List<long[]> blocks=new ArrayList<>();
            check(Arrays.equals(unpack(packed,wide,1,blocks),plain),"stream "+i+(wide?" of Deflate64":""));
            if(!wide)check(Arrays.equals(java(packed),plain),"Java reads stream "+i+" in another way");
            if(plain.length<3000000)resume(packed,wide,plain,blocks);
            streams++;resumed+=blocks.size();longest=Math.max(longest,plain.length);
            if(i>=150)continue;
            // Cut anywhere, it must say so and not go on forever. And whatever else has become of it, it must come to an end.
            for(int n=0;n<20;n++){
                byte[] cut=Arrays.copyOf(packed,random.nextInt(packed.length));
                try{unpack(cut,wide,1,new ArrayList<>());check(false,"cut data passed");}catch(IOException expected){/* Good. */}
                byte[] bad=packed.clone();
                for(int k=random.nextInt(3);k>=0;k--)bad[random.nextInt(bad.length)]^=(byte)(1<<random.nextInt(8));
                byte[] ours=null;
                try{ours=unpack(bad,wide,1,new ArrayList<>());}catch(IOException expected){/* Or it is other data. */}
                if(!wide)check(Arrays.equals(ours,java(bad)),"another verdict than Java's about damaged data");
            }
        }
        // What real packers make: every level and way of zlib, also with the empty blocks that it writes when it is told to flush.
        byte[] mixed=new byte[3000000],words="the game goes on where it was, and the exile wakes on the coast ".getBytes();
        for(int at=0;at<mixed.length;){
            int kind=random.nextInt(4),n=Math.min(mixed.length-at,1+random.nextInt(90000)),back=1+random.nextInt(Math.max(1,Math.min(at,60000)));
            for(int k=0;k<n;k++,at++)mixed[at]=kind==0?(byte)random.nextInt():kind==1?words[random.nextInt(4)*13+k%13]:kind==2?(byte)7:at<back?0:mixed[at-back];
        }
        for(int level=0;level<=9;level+=level==1?4:1)for(int strategy:new int[]{Deflater.DEFAULT_STRATEGY,Deflater.FILTERED,Deflater.HUFFMAN_ONLY})for(boolean flushes:new boolean[]{false,true}){
            byte[] packed=deflate(mixed,level,strategy,flushes);
            check(Arrays.equals(java(packed),mixed),"the test itself packs wrongly");
            List<long[]> blocks=new ArrayList<>();
            check(Arrays.equals(unpack(packed,false,100000,blocks),mixed),"level "+level+", strategy "+strategy);
            check(!blocks.isEmpty(),"no block reported");
            resume(packed,false,mixed,blocks);
            streams++;resumed+=blocks.size();
        }
        check(unpack(deflate(new byte[0],6,0,false),false,1,new ArrayList<>()).length==0,"nothing");
        System.out.println(streams+" streams, "+resumed+" places to go on, the largest with "+longest+" bytes");
    }
}
