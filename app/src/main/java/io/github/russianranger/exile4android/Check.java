package io.github.russianranger.exile4android;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * What native/check.c found out without the game: whether the graphics chip draws the right picture, what else the game would
 * find, and how fast this device is at that kind of work. It says after every step how far it has come.
 */
final class Check {
    static final String RESULT="check.txt",PORT="check.port",CORES="check.cores",DRIVER="check.driver";
    /** What one core of a Steam Deck gets done of the work in native/speed.c. Worked out from PCs: nobody has run it there. */
    private static final int DECK=9000;
    private final Map<String,String> facts=new HashMap<>();
    /** Whether the game in this folder is one archive. A game in many files leaves the test nothing to open. */
    private final boolean archive;
    private Check(boolean archive){this.archive=archive;}
    /**
     * Takes the place of the servers during the test. The game has to reach them over the device's own network, so the test
     * looks for this one: its port is in a file, and it sends back what it gets.
     */
    static final class Answer implements Closeable {
        private final ServerSocket door=new ServerSocket(0,4,InetAddress.getByAddress(new byte[]{127,0,0,1}));
        private final File port;
        /** @param box where the test looks for the port */
        Answer(File box)throws IOException {
            port=new File(box,PORT);
            try{Files.write(port.toPath(),String.valueOf(door.getLocalPort()).getBytes(StandardCharsets.US_ASCII));}
            catch(IOException e){door.close();throw e;}
            Thread clerk=new Thread(this::serve,"test");clerk.setDaemon(true);clerk.start();
        }
        private void serve(){
            while(!door.isClosed())try(Socket caller=door.accept()){
                caller.setSoTimeout(5000);
                byte[] word=new byte[4];
                new DataInputStream(caller.getInputStream()).readFully(word);
                caller.getOutputStream().write(word);
            }catch(IOException next){/* Closed, or nobody that belongs to the test. */}
        }
        @Override public void close(){
            try{door.close();Files.deleteIfExists(port.toPath());}
            catch(IOException left){/* The next test writes it anew. */}
        }
    }
    /**
     * The last result, or null.
     *
     * @param box where the test has left it
     * @param client the folder of the game, or null before there is one
     */
    static Check read(File box,File client){
        Check check=new Check(client!=null&&new File(client,"Content.ggpk").isFile());
        try{
            File file=new File(box,RESULT),driver=new File(box,DRIVER);
            if(file.length()>8192)return null;
            for(String line:new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8).split("\\R")){
                int at=line.indexOf('=');
                if(at>0)check.facts.put(line.substring(0,at),line.substring(at+1).trim());
            }
            // The app has noted this one itself.
            if(driver.isFile())check.facts.put("driver",new String(Files.readAllBytes(driver.toPath()),StandardCharsets.UTF_8));
        }catch(IOException none){return null;}
        return check.facts.containsKey("stage")?check:null;
    }
    private String fact(String name){return facts.getOrDefault(name,"");}
    private int number(String name){return fact(name).matches("[0-9]{1,9}")?Integer.parseInt(fact(name)):0;}
    /** Pictures in a second. */
    double rate(){return number("ms")==0?0:number("frames")*1000d/number("ms");}
    private boolean chip(){return fact("vulkan").contains(", Vulkan ");}
    /** There is a layer around the driver, and that says so in the name. */
    private static String name(String chip){return chip.replaceFirst(", Vulkan .*","").replaceFirst("^Wrapper\\((.*)\\)$","$1");}
    /** Whether it was made with the driver that comes with the runtime. */
    boolean turnip(){return fact("driver").equals(Windows.TURNIP);}
    /** How far a driver has come: 2 if its pictures are right, 1 if it has found the chip at least. */
    int reach(){return draws()?2:chip()?1:0;}
    /** Whether there is nothing more to come. */
    boolean over(){return fact("stage").equals("done")||!fact("end").isEmpty();}
    /** Whether everything was tried and has worked. What nobody has tried is not good. */
    boolean good(){return draws()&&connects()&&opens();}
    /** Whether it has come to the end of its first part. What it measures after that is an extra. */
    private boolean through(){return fact("stage").matches("speed|done");}
    /** Whether the graphics chip has drawn what it should. */
    boolean draws(){return through()&&fact("picture").equals("right")&&rate()>0;}
    /** Also true for a game in many files. */
    private boolean opens(){return !archive||fact("data").equals("0");}
    private boolean connects(){return fact("net").equals("0");}
    /** What the test did not come to, for the player. That is no failure of the game, and no good sign either. */
    private String open(){
        List<String> open=new ArrayList<>();
        if(fact("net").isEmpty()||fact("net").equals("no port"))open.add("whether the game can reach the servers on this device");
        if(archive&&fact("data").isEmpty())open.add("whether the game can open its archive Content.ggpk");
        return String.join(" and ",open);
    }
    /** For the player: what he can count on, or what is wrong and what to try. */
    String text(){
        String last=chip()?"Vulkan finds "+name(fact("vulkan"))+".":"Vulkan finds no graphics chip either.";
        String other=chip()?" "+last+" Try Vulkan under Game settings on the Play page.":" "+last;
        String how=fact("end").equals("crash")?", with a crash":fact("end").equals("silence")?", without an answer":"";
        if(!through()){
            String step=fact("stage").equals("vulkan")?"while it looked for the graphics chip":fact("stage").equals("graphics")?"while DirectX 11 started":fact("stage").equals("picture")?"while it drew":"at its start";
            return "The test stopped "+step+how+"."
                +(fact("stage").matches("graphics|picture")?other:"");
        }
        if(!fact("device").equals("0"))return "DirectX 11 does not start"+(fact("device").isEmpty()?"":", error "+fact("device"))+"."+other;
        if(!draws())return "DirectX 11 starts, but the picture comes out wrong."+other;
        if(!open().isEmpty())return "The graphics work, but the test did not find out "+open()+". Test again.";
        if(!connects())return "The graphics work, but the game could not reach the servers on this device: "+(fact("net").equals("silence")?"no answer":"error "+fact("net"))+". Switch off any VPN or firewall app and test again.";
        if(!opens())return "The graphics work, but the game could not open its archive Content.ggpk as a whole: "+(fact("data").equals("none")?"it is not there":"error "+fact("data"))+". If the game is on a memory card, move it to the internal storage and test again.";
        return String.format(Locale.US,"%s draws %.0f pictures a second. ",fact("chip").isEmpty()?"The graphics chip":name(fact("chip")),rate())
            // There always seems to be a controller. Only a button says that it works.
            +(fact("used").equals("1")?"The controller works.":fact("pad").equals("1")?"No button of the controller was pressed.":"No controller was seen.")
            +(fact("sound").equals("1")?"":" The sound did not play.")
            +(fact("layer").equals("translated")?" The graphics layer runs translated, which costs power.":"")
            +(fact("stage").equals("speed")?" The test stopped while it measured the speed"+how+".":"");
    }
    /** How much of a Steam Deck's work one core does, in percent. */
    private int share(String cores){return Math.round(number(cores)*100f/DECK);}
    /** For the player: a first estimate of how the game will run, and what to change. Empty if nothing was measured. */
    String speed(){
        List<String> text=new ArrayList<>();
        int cool=share(number("full")>0?"one":"cool"),full=share(number("full")>0?"full":"one"),best=Math.max(cool,full);
        if(best>0)text.add("One core does "+(cool>0?cool+" % of a Steam Deck core's work in cool mode and "+full+" % at full speed":full+" % of a Steam Deck core's work")
            // Six tenths of 45 to 60 are 27 to 36. See "Will it reach 30 FPS?" in docs/PLAY.md.
            +". A player reports 45 to 60 FPS there outside the endgame, so 30 FPS look "+(best<45?"out of reach here":best<60?"possible here only in quiet places":cool>=60?"possible here in cool mode":cool>0?"possible here at full speed":"possible here")+".");
        // The weakest chip that the game's maker asks for, as far as a picture of this size needs it.
        if(number("flops")>0&&number("texels")>0)text.add(number("flops")>=630&&number("texels")>=26000?"The graphics chip is strong enough for 1280 × 720."
            :"The graphics chip looks weak for 1280 × 720. Try a lower resolution in the game's menu if it stutters.");
        if(number("one")>0&&number("swapped")>0){
            boolean fast=fact("ordered").equals("0");
            int more=Math.round((fast?number("one")*100f/number("swapped"):number("swapped")*100f/number("one"))-100);
            text.add(more>=10?"Fast translation is "+more+" % faster than the careful one."+(fast?"":" Try it when everything else works.")
                :"Fast translation brings "+(more<1?"nothing":"only "+more+" %")+" here"+(fast?". The careful one is the better choice.":", so leave it off."));
        }
        if(number("disk")>0&&number("disk")<40)text.add("The storage with the game is slow, with "+number("disk")+" MB a second. The internal storage would load faster.");
        return String.join(" ",text);
    }
    /** Everything, for the report. */
    @Override public String toString(){return new TreeMap<>(facts).toString();}
}
