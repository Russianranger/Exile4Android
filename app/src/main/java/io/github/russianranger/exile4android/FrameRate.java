package io.github.russianranger.exile4android;

import java.util.*;

/** The frame rate of the game, from the pictures that it has shown on the screen. */
final class FrameRate {
    /** A time in which more or less nothing was shown is a stall, and counts for itself. */
    private static final double STOOD=1;
    private final Deque<Double> recent=new ArrayDeque<>();
    /** During play: for how many seconds, and how many pictures in each of them. */
    private final List<double[]> turns=new ArrayList<>();
    private long at=-1;
    private int seen,stood,stalls;

    /**
     * Called every few seconds.
     *
     * @param now milliseconds that do not advance while the device sleeps
     * @param pictures how many there have been so far
     * @param still how often one has stood still for a second so far
     * @param playing whether a character is in the world. Menus do not count for the session.
     * @param frozen whether the game was kept still since the last look, because nobody could see it
     */
    void look(long now,int pictures,int still,boolean playing,boolean frozen){
        double took=at<0?0:(now-at)/1000d,rate=took>0?(pictures-seen)/took:0;
        int more=still-stood;
        boolean counts=at>=0&&!frozen&&took>0&&pictures>=seen;
        at=now;seen=pictures;stood=still;
        if(frozen)recent.clear();
        if(!counts)return;
        if(playing)stalls+=Math.max(0,more);
        if(rate<STOOD)return;
        recent.add(rate);
        if(recent.size()>3)recent.remove();
        if(playing&&turns.size()<100000)turns.add(new double[]{took,rate});
    }
    /** For the screen: the last quarter of a minute, or empty. */
    String live(){
        if(recent.isEmpty())return "";
        double sum=0;
        for(double rate:recent)sum+=rate;
        return String.format(Locale.US,"%.0f FPS",sum/recent.size());
    }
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
}
