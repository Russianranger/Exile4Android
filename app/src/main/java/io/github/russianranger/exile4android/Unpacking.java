package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.CRC32;

/**
 * Unpacks the player's Windows game from a ZIP file. Until it is complete its folder has another name, so that nobody takes
 * half a game for a whole one. This can be stopped at any moment, also by a power cut, and goes on where it was.
 */
final class Unpacking {
    /** What this needs from the app, besides telling the screen. */
    interface Host {
        /** The game's programs are there, and the index of a Steam copy. Throws if the servers cannot run this version. */
        void look(File folder)throws Exception;
        /** Sees to it that everything written up to now outlives a power cut. */
        void flush()throws Exception;
    }
    /** The game in a ZIP file. */
    static final class Game {
        /** Its folder there with a slash at the end, or nothing. */
        final String inside;
        final boolean steam;
        /** First those that tell the version, and then all others as they lie in the ZIP. */
        final List<Zip.Entry> files=new ArrayList<>();
        private int first;
        /** Of all files when they are unpacked. */
        long size;
        private Game(String inside,boolean steam){this.inside=inside;this.steam=steam;}
        private String name(Zip.Entry file){return file.name.substring(inside.length());}
    }
    static final String NAME="Path of Exile";
    private static final String UNFINISHED=" (unpacking)",NOTE="unpacking.txt",ARCHIVE="Content.ggpk",INDEX="Bundles2/_.index.bin";
    private static final List<String> PROGRAMS=Arrays.asList("pathofexile.exe","pathofexilesteam.exe","game.exe");
    /** Any program of the game is far larger. A small launcher can have the same name. */
    private static final long PROGRAM=16L<<20;
    /** What Prepare puts beside the game, and some room. */
    private static final long SPARE=1000000000L;
    /** Names that no file on Windows can have, and those that lead out of the folder. */
    private static final Pattern ODD=Pattern.compile("[\\x00-\\x1f:*?\"<>|]|(?:^|/)[.]{0,2}(?:/|$)");
    private static final String ELSEWHERE=" Unpack it with a file manager, and then choose the folder.";

    /** Finds the game in a ZIP file, wherever it is in there, or says why it cannot be unpacked. */
    static Game find(Zip zip)throws Stop {
        Map<String,Boolean> places=new LinkedHashMap<>();
        Map<String,Long> programs=new HashMap<>();
        Zip.Entry largest=null;
        boolean epic=false;
        long packed=0;
        for(Zip.Entry one:zip.entries){
            String lower=one.name.toLowerCase(Locale.ROOT);
            int cut=one.name.lastIndexOf('/')+1;
            if(lower.endsWith("/"+INDEX.toLowerCase(Locale.ROOT))||lower.equals(INDEX.toLowerCase(Locale.ROOT)))places.put(one.name.substring(0,one.name.length()-INDEX.length()),true);
            else if(lower.substring(cut).equals(ARCHIVE.toLowerCase(Locale.ROOT)))places.putIfAbsent(one.name.substring(0,cut),false);
            else if(PROGRAMS.contains(lower.substring(cut))&&one.size>=PROGRAM)programs.merge(one.name.substring(0,cut),one.size,Math::max);
            epic|=lower.endsWith("pathofexileegs.exe");
            if(largest==null||one.size>largest.size)largest=one;
            packed+=one.packed;
        }
        // Some programs, for example on a Mac, only write the last 32 bits of a size. What they have left out is still there.
        if(zip.length-packed>=1L<<32)throw new Stop("This ZIP says that its large files are smaller than they are. The program that made it cannot handle files over 4 GB."+ELSEWHERE);
        String inside=null;
        for(String place:places.keySet())if(programs.containsKey(place)&&(inside==null||place.length()<inside.length()))inside=place;
        if(inside==null){
            if(!places.isEmpty())throw new Stop(epic?"This is the Epic Games version. The server needs the standalone or the Steam game.":"The game in this ZIP lacks its program, PathOfExile.exe.");
            if(largest!=null&&largest.name.toLowerCase(Locale.ROOT).matches(".*[.](?:zip|7z|rar|iso|tar|[gx]z|zst|[0-9]{3})"))
                throw new Stop("This ZIP only holds another archive, "+largest.name+"."+ELSEWHERE);
            throw new Stop("There is no game in this ZIP. It has to hold PathOfExile.exe and Content.ggpk, or Bundles2 for a Steam copy.");
        }
        Game game=new Game(inside,places.get(inside));
        Set<String> names=new HashSet<>();
        for(Zip.Entry one:zip.entries){
            if(!one.name.startsWith(inside)||one.folder())continue;
            String name=game.name(one),lower=name.toLowerCase(Locale.ROOT);
            // A wrong start of the Steam game leaves a small archive, which would hide the real files. The other one is ours.
            if(game.steam&&lower.equals(ARCHIVE.toLowerCase(Locale.ROOT))&&one.size<1L<<30||lower.equals(NOTE))continue;
            if(one.locked)throw new Stop("This ZIP has a password, and the app cannot ask for one."+ELSEWHERE);
            if(one.method!=Zip.STORED&&one.method!=Zip.DEFLATE&&one.method!=Zip.DEFLATE64)
                throw new Stop("This ZIP is packed with "+Zip.kind(one.method)+", which the app does not know."+ELSEWHERE);
            if(ODD.matcher(name).find())throw new Stop("This ZIP has a file with an impossible name: "+one.name);
            if(!names.add(lower))throw new Stop("This ZIP has the file "+one.name+" twice.");
            game.files.add(one);
            game.size+=one.size;
        }
        Comparator<Zip.Entry> order=Comparator.comparing(one->!tells(game,one));
        game.files.sort(order.thenComparingLong(one->one.header));
        for(Zip.Entry one:game.files)if(tells(game,one))game.first++;
        return game;
    }
    /** Whether LocalExile looks at this file to find out the version. */
    private static boolean tells(Game game,Zip.Entry one){
        String lower=game.name(one).toLowerCase(Locale.ROOT);
        return PROGRAMS.contains(lower)||game.steam&&lower.equals(INDEX.toLowerCase(Locale.ROOT));
    }

    /** A name that nothing has yet, neither finished nor unfinished. A number would look like the other game. */
    static File free(File parent){
        for(int i=0;;i++){
            File place=new File(parent,NAME+(i==0?"":i==1?" (new)":" (new "+i+")"));
            if(!place.exists()&&(!unfinished(place).exists()||empty(unfinished(place))))return place;
        }
    }
    /** Whether a game of this size has room there, with what comes beside it later. */
    static boolean fits(File parent,long size){return parent.getUsableSpace()>=size+SPARE;}
    static File unfinished(File place){return new File(place.getPath()+UNFINISHED);}
    /** Whether something was begun for this place that can go on. */
    static boolean begun(File place){return new File(unfinished(place),NOTE).isFile();}
    /** Whether a folder is only half unpacked, whatever its name is. */
    static boolean partly(File folder){
        try{return new File(folder,NOTE).isFile()&&!new Note(folder).complete;}
        catch(IOException unreadable){return true;}
    }
    private static boolean empty(File folder){String[] all=folder.list();return all!=null&&all.length==0;}
    /** Deletes what was begun for this place. Only what this has made, which its note tells. */
    static void drop(File place)throws IOException {
        File folder=unfinished(place),note=new File(folder,NOTE);
        if(begun(place)){
            File[] all=folder.listFiles();
            if(all==null)throw new IOException("Cannot be listed");
            // The note goes last. Without it nobody would know whose folder this is.
            for(File one:all)if(!one.equals(note))ProfileStore.remove(one);
            Files.delete(note.toPath());
        }
        if(empty(folder))Files.delete(folder.toPath());
    }
    /** After the app has noted the new place: the folder needs nothing of this any more. */
    static void forget(File place){new File(place,NOTE).delete();}

    /**
     * What is known about an unfinished folder. Each line stands alone, and one that was cut off counts for nothing. Nothing
     * here is trusted: before unpacking goes on, everything that is there is read and compared.
     */
    private static final class Note {
        private static final Pattern ZIP=Pattern.compile("zip ([0-9]+ [0-9a-f]{8})"),PLACE=Pattern.compile("at ([0-9]{1,18}) ([0-9]{1,18}) ([0-9]{1,18}) ([0-9a-f]{8})"),WRONG=Pattern.compile("wrong ([0-9]{1,18}) end");
        private final File file;
        String mark="";
        boolean looked,complete;
        /** For each large file, named by its place in the ZIP: how far it was, by the size. Each has the bit of its data and the checksum up to there. */
        final Map<Long,TreeMap<Long,long[]>> places=new HashMap<>();
        Note(File folder)throws IOException {
            file=new File(folder,NOTE);
            if(!file.isFile())return;
            for(String line:new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8).split("\n")){
                Matcher zip=ZIP.matcher(line),place=PLACE.matcher(line),wrong=WRONG.matcher(line);
                if(zip.matches())mark=zip.group(1);
                else if(line.equals("looked"))looked=true;
                else if(line.equals("complete"))complete=true;
                else if(wrong.matches())places.remove(Long.parseLong(wrong.group(1)));
                else if(place.matches())places.computeIfAbsent(Long.parseLong(place.group(1)),none->new TreeMap<>())
                    .put(Long.parseLong(place.group(3)),new long[]{Long.parseLong(place.group(2)),Long.parseLong(place.group(4),16)});
            }
        }
        void add(String line)throws IOException {
            try(FileOutputStream out=new FileOutputStream(file,true)){out.write(("\n"+line).getBytes(StandardCharsets.UTF_8));}
        }
    }

    private final Zip zip;
    private final Game game;
    private final File place,folder;
    private final Events events;
    private final Host host;
    private Note note;
    /** Also says how often a place to go on is noted. */
    final Inflate inflate=new Inflate();
    private final byte[] part=new byte[1<<20];
    /** Bytes that are unpacked or found to be right, and those that were there before this began. */
    private long done,there;
    /** It reads what is there, which goes much faster than unpacking. */
    private boolean checking;
    /** The time and the bytes of the last looks, to tell how fast it goes. */
    private final ArrayDeque<long[]> looks=new ArrayDeque<>();
    private long shown;
    private File parent;

    /** @param place the folder that the game gets. Nothing may be there yet */
    Unpacking(Zip zip,Game game,File place,Events events,Host host){
        this.zip=zip;this.game=game;this.place=place;this.events=events;this.host=host;
        folder=unfinished(place);
    }
    int percent(){return game.size==0?0:(int)(Math.max(done,there)*100/game.size);}
    static String gigabytes(long bytes){return String.format(Locale.US,"%.1f GB",bytes/1e9);}

    /** Returns when the game is complete in its place. Then the app has to note that, and call {@link #forget}. */
    void run()throws Exception {
        if(place.exists()){
            // Everything was there already, and only the app had not noted it yet.
            Note old=new Note(place);
            if(old.complete&&old.mark.equals(zip.mark))return;
            throw new Stop("There is another folder named \""+place.getName()+"\" by now. Rename or move it, then go on.");
        }
        start();
        for(int i=0;i<game.files.size();i++){
            if(i==game.first)look();
            Zip.Entry one=game.files.get(i);
            File to=new File(folder,game.name(one));
            events.check();
            if(!right(one,to))unpack(one,to);
        }
        look();
        note.add("complete");
        host.flush();
        try{Files.move(folder.toPath(),place.toPath(),StandardCopyOption.ATOMIC_MOVE);}
        catch(IOException e){throw new Stop("The game is complete, but its folder could not get its name. Go on once more.");}
    }

    private void start()throws IOException {
        if(!place.getParentFile().isDirectory())throw new Stop("The place for the game is not there. Insert its memory card.");
        String[] inside=folder.list();
        boolean before=inside!=null&&inside.length>1;
        if(before)for(Zip.Entry one:game.files)there+=Math.min(one.size,new File(folder,game.name(one)).length());
        long needed=game.size-there+SPARE-place.getParentFile().getUsableSpace();
        if(needed>0)throw new Stop("There is not enough room. It needs "+gigabytes(needed+99999999)+" more. Free some, or choose another place.");
        if(inside==null&&!folder.mkdir())throw new Stop("The folder cannot be made there. Choose another place.");
        note=new Note(folder);
        if(note.mark.isEmpty()){
            // Not even the first line of our note is there. Then nothing else here can be ours.
            if(before||inside!=null&&inside.length==1&&!inside[0].equals(NOTE))throw new Stop("There is a folder named \""+folder.getName()+"\" with other files. Rename or move it first.");
            new File(folder,NOTE).delete();
            note.add("# Exile4Android unpacks a game into this folder. It needs this file to go on after an interruption.\nzip "+zip.mark);
            note=new Note(folder);
        }
        if(!note.mark.equals(zip.mark))throw new Stop("This is not the ZIP that was being unpacked. Delete what is there, and begin anew.");
    }
    /** The version has to be right before the many gigabytes follow. */
    private void look()throws Exception {
        if(note.looked)return;
        // Of this one LocalExile only wants to know whether it is there.
        if(!game.steam)new File(folder,ARCHIVE).createNewFile();
        host.look(folder);
        note.add("looked");note.looked=true;
    }

    /** Called with every megabyte. */
    private void step()throws IOException {
        events.check();events.look();
        long now=System.nanoTime()/1000000;
        if(now-shown<500)return;
        shown=now;
        looks.add(new long[]{now,done});
        while(now-looks.peek()[0]>20000)looks.remove();
        long passed=now-looks.peek()[0];
        double rate=passed<3000?0:(done-looks.peek()[1])*1000d/passed;
        events.progress((checking?"Looking at what is there":"Unpacking")+String.format(Locale.US," · %.1f of %.1f GB",done/1e9,(checking?there:game.size)/1e9)
            +(rate<1e5?"":String.format(Locale.US," · %.0f MB/s",rate/1e6)+(checking?"":" · about "+(long)Math.ceil((game.size-done)/rate/60)+" min left")),false);
    }
    /** What was measured of the one says nothing about the other. */
    private void checking(boolean yes){
        if(checking!=yes)looks.clear();
        checking=yes;
    }
    /** Whether this file is complete already. Its checksum decides, because after a power cut its size says nothing. */
    private boolean right(Zip.Entry one,File to)throws IOException {
        if(!to.isFile()||to.length()!=one.size)return false;
        long before=done;
        CRC32 sum=new CRC32();
        checking(true);
        try(RandomAccessFile in=new RandomAccessFile(to,"r")){read(in,one.size,sum);}
        if((int)sum.getValue()==one.crc)return true;
        done=before;
        return false;
    }
    /** Reads so many bytes of what is unpacked already, from where the file stands. */
    private void read(RandomAccessFile in,long count,CRC32 sum)throws IOException {
        while(count>0){
            int n;
            try{n=in.read(part,0,(int)Math.min(part.length,count));}catch(IOException e){throw storage(e);}
            if(n<0)return;
            sum.update(part,0,n);
            count-=n;done+=n;
            step();
        }
    }
    /** How far an unfinished large file is right. The checksum is then the one up to there. */
    private long back(RandomAccessFile in,SortedMap<Long,long[]> places,CRC32 sum)throws IOException {
        long before=done,last=0;
        checking(true);
        for(long most=in.length();;most=last){
            done=before;last=0;
            sum.reset();
            in.seek(0);
            boolean right=true;
            for(Map.Entry<Long,long[]> one:places.headMap(most+1).entrySet()){
                read(in,one.getKey()-last,sum);
                right=(int)sum.getValue()==(int)one.getValue()[1];
                if(!right)break;
                last=one.getKey();
            }
            if(right)return last;
        }
    }

    private final class Out implements Inflate.Sink {
        private final Zip.Entry one;
        private final RandomAccessFile file;
        private final CRC32 sum;
        /** The bit of the file's data where its source begins. */
        private final long first;
        private long size;
        Out(Zip.Entry one,RandomAccessFile file,CRC32 sum,long first,long size){this.one=one;this.file=file;this.sum=sum;this.first=first;this.size=size;}
        public void write(byte[] data,int from,int count)throws IOException {
            if(size+count>one.size)throw Inflate.damaged();
            sum.update(data,from,count);
            try{file.write(data,from,count);}catch(IOException e){throw storage(e);}
            size+=count;done+=count;
            step();
        }
        public void block(long bit,long size)throws IOException {
            try{note.add(String.format(Locale.US,"at %d %d %d %08x",one.header,first+bit,size,(int)sum.getValue()));}
            catch(IOException e){throw storage(e);}
        }
    }
    private void unpack(Zip.Entry one,File to)throws IOException {
        if(!to.getParentFile().equals(parent)){
            parent=to.getParentFile();
            if(!parent.isDirectory()&&!parent.mkdirs())throw storage(new IOException("No folder"));
        }
        try(RandomAccessFile file=new RandomAccessFile(to,"rw")){
            CRC32 sum=new CRC32();
            SortedMap<Long,long[]> places=note.places.get(one.header);
            long size=places==null?0:back(file,places,sum),bit=size==0?0:places.get(size)[0];
            byte[] window=new byte[(int)Math.min(size,Inflate.WINDOW)];
            file.seek(size-window.length);
            file.readFully(window);
            file.setLength(size);
            if(size>0)events.detail("Going on with "+to.getName()+" at "+gigabytes(size));
            checking(false);
            try{
                Out out=new Out(one,file,sum,bit>>>3<<3,size);
                Inflate.Source source=source(one,bit>>>3);
                if(one.method==Zip.STORED)copy(source,out);
                else{
                    inflate.begin(source,one.method==Zip.DEFLATE64,window,size,(int)(bit&7));
                    inflate.run(out);
                }
                if(out.size!=one.size||(int)sum.getValue()!=one.crc)throw Inflate.damaged();
            }catch(Stop|InterruptedIOException reason){throw reason;}
            catch(IOException damaged){
                // Where it went wrong is not known, so nothing of this file counts any more.
                note.add("wrong "+one.header+" end");
                note.places.remove(one.header);
                file.setLength(0);
                throw new Stop(to.getName()+" does not have the checksum that the ZIP gives. Go on once more, because a memory card can also be read wrongly. If it stops here again, the ZIP is damaged. Copy or download it again.");
            }
        }catch(Stop|InterruptedIOException reason){throw reason;}
        catch(IOException e){throw storage(e);}
    }
    private void copy(Inflate.Source source,Out out)throws IOException {
        long noted=out.size;
        for(int n;(n=source.read(part,0,part.length))>0;){
            if(out.size-noted>=inflate.step){out.block(out.size*8-out.first,out.size);noted=out.size;}
            out.write(part,0,n);
        }
    }
    private Inflate.Source source(Zip.Entry one,long from)throws IOException {
        try{
            Inflate.Source data=zip.source(one,from);
            return (into,where,count)->{
                try{return data.read(into,where,count);}catch(IOException e){throw unreadable();}
            };
        }catch(Stop reason){throw reason;}
        catch(IOException e){throw unreadable();}
    }
    private static Stop unreadable(){return new Stop("The ZIP cannot be read any more. Check its memory card, then go on.");}
    /** Something is wrong where the game goes. */
    private static Stop storage(IOException e){
        if(e instanceof Stop)return (Stop)e;
        String reason=String.valueOf(e.getMessage());
        if(reason.contains("ENOSPC")||reason.contains("No space left"))return new Stop("The storage is full. Free some room, then go on.");
        if(reason.contains("EFBIG")||reason.contains("File too large"))return new Stop("That storage cannot hold files over 4 GB. Delete what is there, and choose another place.");
        return new Stop("The game cannot be written there. Check that storage, then go on.");
    }
}
