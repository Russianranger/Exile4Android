package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/**
 * The frame rate of the game, measured by Wine. It counts the pictures that a program shows through Vulkan, as the game
 * does with both of its renderers, and prints the rate about every one and a half seconds if {@link #CHANNELS} asks for it.
 * Winlator throws away what Wine prints, unless "Enable Wine debug" is on in its settings. Then it goes into a file in the
 * shared storage, and this follows it.
 */
final class FrameRate {
    /** For Wine: errors as usual, none of its many remarks, the frame rate, and in front of every line the time. */
    static final String CHANNELS="WINEDEBUG=+timestamp,fixme-all,+fps";
    /** Versions before 0.7.0 asked for this, and Winlator still has it in its shortcut. */
    static final String OLDER="WINEDEBUG=fixme-all,+fps";
    private static final Pattern RATE=Pattern.compile("(?m)^(?: *([0-9]{1,7}[.][0-9]{3}):)?.*@ approx ([0-9]{1,4}[.][0-9]{1,3})fps, total");
    /** At most so much of the file with one look. Anything more is not about the frame rate. */
    private static final int MOST=1<<18;
    /** Wine counts for so many seconds, and then until the next picture. So what is over is how long the last one stood. */
    private static final double TURN=1.5;
    /** A picture that stands for a second is a stall. The game also has them while it loads another area. */
    private static final double STALL=1;

    private final File folder;
    private final long since;
    private final String program;
    private File log;
    private long read;
    /** The next line also covers a time in which nobody could play. */
    private boolean gap=true;
    /** No picture has come for a whole look, although the game could go on. Only matters where Wine does not print the time. */
    private boolean waited;
    private boolean seen;
    private double clock=-1;
    private String rest="";
    private final Deque<Double> recent=new ArrayDeque<>();
    /** During play: for how many seconds, and how many pictures in each of them. */
    private final List<double[]> turns=new ArrayList<>();
    private int stalls;

    /**
     * @param storage the internal shared storage, where Winlator has its folder
     * @param program the start of the file's name: what the shortcut starts, without its ending
     * @param since only a file that was written to after this time of day
     */
    FrameRate(File storage,String program,long since){folder=new File(storage,"Winlator/logs");this.program=program;this.since=since;}

    /**
     * Reads what is new since the last look, some seconds ago.
     *
     * @param playing whether a character is in the world. Menus do not count for the session.
     * @param frozen whether Winlator has kept the game frozen since then, for example because something covered it
     */
    void look(boolean playing,boolean frozen){
        if(frozen)gap=true;
        File[] all=folder.listFiles(f->f.getName().matches(Pattern.quote(program)+"_[0-9_-]+[.]txt")&&f.lastModified()>=since);
        if(all==null||all.length==0)return;
        // Their names end with the time of the start. After a new start of the game there is a new one.
        File newest=Collections.max(Arrays.asList(all),Comparator.comparing(File::getName));
        if(!newest.equals(log)){log=newest;read=0;rest="";clock=-1;gap=true;recent.clear();}
        int found=0;
        try(RandomAccessFile in=new RandomAccessFile(log,"r")){
            long size=in.length();
            if(size-read>MOST){read=size-MOST;rest="";gap=true;}
            byte[] data=new byte[(int)Math.max(0,size-read)];
            in.seek(read);in.readFully(data);read=size;
            String text=rest+new String(data,StandardCharsets.ISO_8859_1);
            int end=text.lastIndexOf('\n')+1;
            rest=text.length()-end>4096?"":text.substring(end);
            for(Matcher m=RATE.matcher(text.substring(0,end));m.find();found++)count(m.group(1)==null?-1:Double.parseDouble(m.group(1)),Double.parseDouble(m.group(2)),playing);
        }catch(IOException gone){/* The next look finds it again. */}
        if(found>0)seen=true;
        else{recent.clear();waited=!gap;}
    }
    private void count(double at,double rate,boolean playing){
        double took=at<0||clock<0||at<clock?-1:at-clock;
        clock=at;
        boolean late=waited;
        waited=false;
        // The very first line says 0. Nobody has seen a picture before it.
        if(gap){gap=false;return;}
        if(took<0?late||rate<1:took-TURN>=STALL||rate<1){
            if(playing)stalls++;
            return;
        }
        recent.add(rate);
        if(recent.size()>10)recent.remove();
        if(playing&&turns.size()<100000)turns.add(new double[]{took<0?TURN:took,rate});
    }
    /** For the screen: the last quarter of a minute, or empty. */
    String live(){
        if(recent.isEmpty())return "";
        double sum=0;
        for(double rate:recent)sum+=rate;
        return String.format(Locale.US,"%.0f FPS",sum/recent.size());
    }
    /** Whether Winlator keeps what Wine says about it. */
    boolean seen(){return seen;}
    /** Whether there is enough for a statement about the session: at least half a minute of play. */
    boolean known(){return length()>=29;}
    private double length(){
        double sum=0;
        for(double[] turn:turns)sum+=turn[0];
        return sum;
    }
    /** Half of the time it was faster than this. */
    double usual(){return part(.5);}
    /** The slowest twentieth of the time was at this rate or below. Stalls are not in there, they count for themselves. */
    double low(){return part(.05);}
    private double part(double which){
        List<double[]> sorted=new ArrayList<>(turns);
        sorted.sort(Comparator.comparingDouble(turn->turn[1]));
        double left=which*length();
        for(double[] turn:sorted)if((left-=turn[0])<=0)return turn[1];
        return 0;
    }
    /** How often the picture has stood still for a second or more. */
    int stalls(){return stalls;}
    /** For the player. The second number is no worst case: for a twentieth of the time it was even slower. */
    static String text(String usual,String low){return usual+" FPS, slowest 5 %: "+low;}
    /** For the report, or empty. */
    String summary(){
        return known()?text(String.format(Locale.US,"%.0f",usual()),String.format(Locale.US,"%.0f",low()))+(stalls==0?"":" · stood still "+stalls+"×, loading included"):"";
    }

    /** Whether a program that has just drawn pictures in Winlator has left its rate there. So the setting is on. */
    static boolean on(File storage,String program,long since){
        FrameRate test=new FrameRate(storage,program,since);
        test.look(false,false);
        return test.seen();
    }
}
