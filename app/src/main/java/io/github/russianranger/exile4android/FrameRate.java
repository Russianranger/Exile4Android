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
    /** For Wine: errors as usual, none of its many remarks, and the frame rate. */
    static final String CHANNELS="WINEDEBUG=fixme-all,+fps";
    private static final Pattern RATE=Pattern.compile("@ approx ([0-9]{1,4}[.][0-9]{1,3})fps, total");
    /** At most so much of the file with one look. Anything more is not about the frame rate. */
    private static final int MOST=1<<18;

    private final File folder;
    private final long since;
    private final String program;
    private File log;
    private long read;
    private boolean gap=true,seen;
    private String rest="";
    private final Deque<Double> recent=new ArrayDeque<>();
    private final List<Double> rates=new ArrayList<>();

    /**
     * @param storage the internal shared storage, where Winlator has its folder
     * @param program the start of the file's name: what the shortcut starts, without its ending
     * @param since only a file that was written to after this time of day
     */
    FrameRate(File storage,String program,long since){folder=new File(storage,"Winlator/logs");this.program=program;this.since=since;}

    /**
     * Reads what is new since the last look, some seconds ago.
     *
     * @param playing whether a character is in the world. Menus and loading screens do not count for the session.
     */
    void look(boolean playing){
        File[] all=folder.listFiles(f->f.getName().matches(Pattern.quote(program)+"_[0-9_-]+[.]txt")&&f.lastModified()>=since);
        if(all==null||all.length==0)return;
        // Their names end with the time of the start. After a new start of the game there is a new one.
        File newest=Collections.max(Arrays.asList(all),Comparator.comparing(File::getName));
        if(!newest.equals(log)){log=newest;read=0;rest="";gap=true;recent.clear();}
        int found=0;
        try(RandomAccessFile in=new RandomAccessFile(log,"r")){
            long size=in.length();
            if(size-read>MOST){read=size-MOST;rest="";}
            byte[] data=new byte[(int)Math.max(0,size-read)];
            in.seek(read);in.readFully(data);read=size;
            String text=rest+new String(data,StandardCharsets.ISO_8859_1);
            int end=text.lastIndexOf('\n')+1;
            rest=text.length()-end>4096?"":text.substring(end);
            for(Matcher m=RATE.matcher(text.substring(0,end));m.find();){
                double rate=Double.parseDouble(m.group(1));
                found++;
                // The first one after a while without pictures also covers that while.
                if(gap||rate<1){gap=false;continue;}
                recent.add(rate);
                if(recent.size()>10)recent.remove();
                if(playing&&rates.size()<100000)rates.add(rate);
            }
        }catch(IOException gone){/* The next look finds it again. */}
        if(found==0){gap=true;recent.clear();}else seen=true;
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
    boolean known(){return rates.size()>=20;}
    /** Half of the time it was faster than this. */
    double usual(){return part(.5);}
    /** The rate of the worst twentieth of the time. */
    double low(){return part(.05);}
    private double part(double which){
        List<Double> sorted=new ArrayList<>(rates);
        Collections.sort(sorted);
        return sorted.isEmpty()?0:sorted.get((int)(which*(sorted.size()-1)));
    }
    /** For the report, or empty. */
    String summary(){return known()?String.format(Locale.US,"%.0f FPS, at worst %.0f",usual(),low()):"";}

    /** Whether a program that has just drawn pictures in Winlator has left its rate there. So the setting is on. */
    static boolean on(File storage,String program,long since){
        FrameRate test=new FrameRate(storage,program,since);
        test.look(false);
        return test.seen();
    }
}
