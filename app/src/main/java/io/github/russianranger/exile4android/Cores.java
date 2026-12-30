package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** The kinds of processor cores. The Thor has three small ones, four large ones and one very large one. */
final class Cores {
    static final class Group {
        final File folder;
        /** Such as "0 1 2". */
        final String cores;
        final int fastest;
        Group(File folder,String cores,int fastest){this.folder=folder;this.cores=cores;this.fastest=fastest;}
    }
    /** From the slowest to the fastest, or empty if the system does not tell. */
    static List<Group> groups(){return groups(new File("/sys/devices/system/cpu/cpufreq"));}
    static List<Group> groups(File home){
        List<Group> found=new ArrayList<>();
        File[] all=home.listFiles(f->f.getName().matches("policy[0-9]+"));
        if(all!=null)for(File folder:all){
            String cores=text(new File(folder,"related_cpus"));
            int fastest=number(new File(folder,"cpuinfo_max_freq"));
            if(cores.matches("[0-9]+( [0-9]+)*")&&fastest>0)found.add(new Group(folder,cores,fastest));
        }
        found.sort(Comparator.comparingInt(group->group.fastest));
        return found;
    }
    /** The small cores for a command line, such as "0,1,2". Empty if all are of one kind, or there are too few of them. */
    static String small(List<Group> groups){
        if(groups.size()<2)return "";
        String cores=groups.get(0).cores.replace(' ',',');
        return cores.contains(",")?cores:"";
    }
    /**
     * The cores for the game in cool mode, such as "3,4,5,6": not the small ones, which the servers have, and not a single
     * fastest one, which needs the most power of all. Empty if fewer than four are left.
     */
    static String game(List<Group> groups){
        List<Integer> cores=small(groups).isEmpty()?new ArrayList<>():middle(groups);
        return cores.size()<4?"":list(cores);
    }
    /** For the servers in cool mode, while the small cores are not enough. */
    static String more(List<Group> groups){
        if(small(groups).isEmpty())return "";
        List<Integer> cores=middle(groups);
        for(String core:groups.get(0).cores.split(" "))cores.add(Integer.parseInt(core));
        return list(cores);
    }
    private static List<Integer> middle(List<Group> groups){
        List<Integer> cores=new ArrayList<>();
        for(int i=1;i<groups.size();i++){
            String[] some=groups.get(i).cores.split(" ");
            if(some.length==1&&i==groups.size()-1&&cores.size()>=4)continue;
            for(String core:some)cores.add(Integer.parseInt(core));
        }
        return cores;
    }
    /**
     * What the game would have in the other mode, for the test in native/check.c: such as "ff full" in cool mode, and "78 cool"
     * without it. Each bit is a core. Empty if the mode changes nothing for the game.
     */
    static String others(List<Group> groups,boolean cool){
        if(game(groups).isEmpty())return "";
        long bits=0;
        if(cool)for(Group group:groups)bits|=mask(group.cores);
        else bits=mask(game(groups).replace(',',' '));
        return Long.toHexString(bits)+(cool?" full":" cool");
    }
    private static long mask(String cores){
        long bits=0;
        for(String core:cores.split(" "))bits|=1L<<Integer.parseInt(core);
        return bits;
    }
    /** Every core that there is. */
    static String all(List<Group> groups){
        List<Integer> cores=new ArrayList<>();
        for(Group group:groups)for(String core:group.cores.split(" "))cores.add(Integer.parseInt(core));
        return list(cores);
    }
    /**
     * Keeps a thread of this app on some cores, and whatever it starts from then on. Java has no call for that, but the
     * system's own tool can do it. Android may undo it when the app comes to the front or leaves it.
     * @param cores such as "0,1,2"
     * @return whether the thread is there now
     */
    static boolean keep(int thread,String cores){
        long wanted=mask(cores.replace(',',' '));
        if(allowed(thread)==wanted)return true;
        try{
            Process tool=new ProcessBuilder("taskset","-p",Long.toHexString(wanted),String.valueOf(thread)).redirectErrorStream(true).start();
            tool.getOutputStream().close();
            // It says what it has done.
            try(InputStream said=tool.getInputStream()){while(said.read()>=0);}
            if(tool.waitFor()!=0)return false;
        }catch(IOException|InterruptedException none){return false;}
        return (allowed(thread)&~wanted)==0;
    }
    /** The cores that a thread of this app may use. Each bit is one. */
    private static long allowed(int thread){
        for(String line:text(new File("/proc/self/task/"+thread+"/status")).split("\n"))if(line.startsWith("Cpus_allowed:")){
            String bits=line.substring(13).trim().replace(",","");
            return Long.parseUnsignedLong(bits.substring(Math.max(0,bits.length()-16)),16);
        }
        return -1;
    }
    private static String list(List<Integer> cores){
        Collections.sort(cores);
        return cores.toString().replaceAll("[^0-9,]","");
    }
    static int number(File file){
        try{return Integer.parseInt(text(file));}catch(NumberFormatException unknown){return 0;}
    }
    static String text(File file){
        try{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.US_ASCII).trim();}
        catch(IOException closed){return "";}
    }
}
