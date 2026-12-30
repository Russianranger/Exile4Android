package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Power, heat and the end of a session, with a device and a game that exist only here. */
public final class VitalsTest {
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    private static Vitals.Reading reading(long at,long current,int temperature,int heat){
        Vitals.Reading r=new Vitals.Reading();
        r.at=at;r.current=current;r.millivolts=4000;r.temperature=temperature;r.heat=heat;r.level=80;r.clocks=new int[]{1000,2000,3000};
        return r;
    }
    private static void measuring(){
        check(new Vitals().summary().isEmpty()&&new Vitals().live().isEmpty(),"nothing measured");
        // Microamperes or milliamperes, with either sign: the same 6 W.
        for(long current:new long[]{1500000,-1500000,1500,-1500})check(Math.abs(reading(0,current,300,0).watts()-6)<.001,"6 W from "+current);
        Vitals v=new Vitals();
        for(int i=0;i<=360;i++)v.add(reading(i*5000L,i<180?-1000000:-2000000,300+i/4,i<300?0:2));
        check(Math.abs(v.watts()-6)<.05,"average of 4 and 8 W: "+v.watts());
        check(v.summary().equals("6.0 W · battery 30 to 39 °C · at most warm, some throttling · cores at 1.0 / 2.0 / 3.0 GHz"),v.summary());
        check(v.live().equals("8.0 W · battery 39 °C · warm, some throttling"),v.live());
        // On a device that lets apps read the processor's own sensors.
        Vitals core=new Vitals();
        for(int i=0;i<=20;i++){Vitals.Reading r=reading(i*5000L,-1500000,300,0);r.processor=i==7?88:71;core.add(r);}
        check(core.live().equals("6.0 W · processor 71 °C · battery 30 °C")&&core.summary().startsWith("6.0 W · processor at most 88 °C · battery 30 to 30 °C"),core.live()+" / "+core.summary());
        // A device that slept draws nothing worth counting, and neither does one on a charger.
        double before=v.watts();
        v.add(reading(9000000,-3000000,300,0));
        check(v.watts()==before,"time asleep was counted");
        Vitals plugged=new Vitals();
        for(int i=0;i<20;i++){Vitals.Reading r=reading(i*5000L,3000000,310,0);r.charging=true;plugged.add(r);}
        check(plugged.watts()==0&&plugged.live().startsWith("charging · battery 31 °C")&&!plugged.summary().contains("W ·"),plugged.live()+" / "+plugged.summary());
        // The lid is closed for 40 minutes. After 20 seconds the device sleeps, and something wakes it once for a moment.
        long[][] looks={{0,0,0},{5,5,0},{10,10,1},{15,15,1},{20,20,1},{30,30,1},{1230,32,1},{1235,37,1},{2410,40,0},{2415,45,0}};
        for(String how:new String[]{"sleeps","awake","charging"}){
            Vitals lid=new Vitals();
            for(long[] look:looks){
                // What the device draws in the dark says nothing about the game.
                Vitals.Reading r=reading(look[0]*1000,look[2]==1?-9000000:-1500000,300,0);
                r.awake=how.equals("awake")?r.at:look[1]*1000;r.dark=look[2]==1;r.charging=how.equals("charging")&&look[0]==20;
                lid.add(r);
            }
            check(lid.dark()==40&&lid.asleep()==(how.equals("sleeps")?40:how.equals("awake")?0:-1),how+": "+lid.dark()+" min, asleep "+lid.asleep());
            check(Math.abs(lid.watts()-6)<.001,how+": "+lid.watts()+" W");
        }
        // Without anything to read there is nothing to say, and no alarm.
        Vitals none=new Vitals();
        for(int i=0;i<20;i++){Vitals.Reading r=new Vitals.Reading();r.at=i*5000L;r.clocks=new int[]{0,0};none.add(r);}
        check(none.live().isEmpty()&&none.summary().isEmpty()&&!none.warm()&&!none.tooHot(),"["+none.live()+"]["+none.summary()+"]");

        // Unpacking a game waits when it gets warm, and goes on when it is clearly cooler, not just below the same limit.
        int[][] limits={{300,40,0,0,1},{399,79,2,0,1},{410,60,0,0,0},{429,94,1,0,0},{430,60,0,1,0},{300,95,0,1,0},{300,60,3,1,0},{0,0,-1,0,1}};
        for(int[] one:limits){
            Vitals.Reading now=new Vitals.Reading();
            now.temperature=one[0];now.processor=one[1];now.heat=one[2];
            Vitals unpacking=new Vitals();
            check(unpacking.cooled(),"nothing is known yet");
            unpacking.add(now);
            check(Vitals.warm(now)==(one[3]==1)&&unpacking.cooled()==(one[4]==1),"battery "+one[0]+", processor "+one[1]+", heat "+one[2]);
        }
        Vitals.Reading battery=new Vitals.Reading(),processor=new Vitals.Reading(),state=new Vitals.Reading();
        battery.temperature=450;battery.processor=99;processor.temperature=300;processor.processor=96;state.heat=3;
        check((Vitals.warmth(battery)+", "+Vitals.warmth(processor)+", "+Vitals.warmth(state)).equals("battery 45 °C, processor 96 °C, heat state hot, strong throttling"),Vitals.warmth(state));
    }

    private static File client;
    private static void game(String line)throws IOException {
        File own=ClientFolder.own(client);
        ProfileStore.mkdir(own);
        Files.write(new File(own,GameState.STATUS).toPath(),line.getBytes(StandardCharsets.US_ASCII));
    }
    private static void states()throws Exception {
        check(GameState.read(client).kind.isEmpty(),"no file");
        for(String odd:new String[]{"","run","run 1 2","end 1 2 3 4","crash 1 2 3 4","run 1 2 3 4000","run 1 2 3 0123456789","jump 1 2 3","wait 1 2 3 x","wait 1 2 3","none 1 2 3"}){game(odd);check(GameState.read(client).kind.isEmpty(),odd);}
        game("wait\r\n");check(GameState.read(client).kind.equals("wait")&&!GameState.read(client).runs()&&!GameState.read(client).over(),"wait");
        game("none\r\n");check(GameState.read(client).over()&&GameState.read(client).failed()&&!GameState.read(client).runs()&&GameState.read(client).end().equals("The game did not start"),"none");
        game("run 600 1200000 3072\r\n");
        GameState run=GameState.read(client);
        check(run.runs()&&!run.over()&&run.end().isEmpty()&&run.cost().equals("game 2.0 cores, 3.0 GB")&&run.thread==-1,run.cost());
        game("run 610 1200000 3072 97\r\n");check(GameState.read(client).runs()&&GameState.read(client).thread==97&&GameState.read(client).megabytes==3072,"busiest thread");
        game("end 1200 9 0 00000000\r\n");check(GameState.read(client).end().equals("The game closed after 20 min")&&!GameState.read(client).failed(),GameState.read(client).end());
        game("end 14 9 0 c0000005\r\n");check(GameState.read(client).end().equals("The game closed after 14 s, code c0000005")&&GameState.read(client).failed(),GameState.read(client).end());
        game("end 10 9 0 00000000\r\n");check(GameState.read(client).end().equals("The game closed after 10 s")&&GameState.read(client).failed(),"closed at once");
        game("crash 90 9 1000\r\n");check(GameState.read(client).end().equals("The game crashed after 90 s")&&GameState.read(client).runs()&&GameState.read(client).over(),"crash");
        GameState.close(client);GameState.forget(client);
        check(ClientFolder.own(client).list().length==0,"leftovers of the last game");
    }

    /** The helper as another process, which holds its lock for as long as it lives. */
    private static Process helper()throws Exception {
        Process holder=new ProcessBuilder(System.getProperty("java.home")+"/bin/java","-cp",System.getProperty("java.class.path"),VitalsTest.class.getName(),
            new File(ClientFolder.own(client),GameState.LOCK).getPath()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        check(new BufferedReader(new InputStreamReader(holder.getInputStream())).readLine().equals("held"),"no lock");
        return holder;
    }
    private static void hold(String path)throws Exception {
        try(java.nio.channels.FileChannel file=java.nio.channels.FileChannel.open(Paths.get(path),StandardOpenOption.CREATE,StandardOpenOption.WRITE)){
            System.out.println(file.tryLock(0,1,false)==null?"refused":"held");
            Thread.sleep(300000);
        }
    }
    private static void lost()throws Exception {
        game("run 600 1200000 3072");
        new File(ClientFolder.own(client),GameState.LOCK).createNewFile();
        check(GameState.read(client).runs(),"a lock that nobody has ever held says nothing");
        Process holder=helper();
        try{
            check(GameState.read(client).runs(),"helper at work");
            new ProcessBuilder("kill","-STOP",String.valueOf(holder.pid())).start().waitFor();
            check(GameState.read(client).runs(),"frozen is not gone");
            holder.destroyForcibly().waitFor();
            GameState gone=GameState.read(client);
            check(gone.gone&&!gone.runs()&&gone.over()&&!gone.failed()&&gone.end().equals("The game was closed after 10 min"),gone.end());
            game("run 20 1200 3072");check(GameState.read(client).failed(),"closed before anybody could have played");
            game("wait");check(GameState.read(client).end().equals("The game did not start"),"closed while it was starting: "+GameState.read(client).end());
            game("crash 90 9 1000");check(GameState.read(client).end().equals("The game crashed after 90 s")&&!GameState.read(client).runs(),"closed after a crash");
            game("end 1200 9 0 00000000");check(!GameState.read(client).gone&&GameState.read(client).end().equals("The game closed after 20 min"),"it had ended before");
            GameState.forget(client);
            game("run 600 1200000 3072");check(GameState.read(client).runs(),"the next one starts from nothing");
        }finally{holder.destroyForcibly();}

        // The player leaves through Winlator's own menu. Nothing is left to say so.
        Stage s=new Stage(true);
        s.line="run 1200 600000 4096";holder=helper();
        try{
            check(s.run(60,false)==-1,"stopped in the middle of the game");
            holder.destroyForcibly().waitFor();
            // Only the helper can have failed. The game server still has its player.
            s.players=1;check(s.run(60,false)==-1,"stopped although he plays");
            s.players=0;long begun=s.now/1000,ended=s.run(60,false);
            check(ended-begun>=5&&ended-begun<=15&&s.closes==0&&s.watch.reason().equals("The game was closed after 20 min")&&!s.watch.failed(),"after "+(ended-begun)+" s: "+s.watch.reason());
            // He leaves a few seconds after the start, because the picture stays black. That has to be noticed as well.
            s=new Stage(true);
            s.line="wait";holder=helper();s.run(2,false);s.line="run 0 100 40";s.run(2,false);
            holder.destroyForcibly().waitFor();
            begun=s.now/1000;ended=s.run(60,false);
            check(ended-begun>=5&&ended-begun<=15&&s.watch.failed()&&s.watch.reason().equals("The game was closed after 0 s"),"left at once, after "+(ended-begun)+" s: "+s.watch.reason());
            // He presses the button in this app instead. There is nothing to wait for, and nothing to ask.
            s=new Stage(true);
            s.line="run 1200 600000 4096";holder=helper();s.run(20,false);holder.destroyForcibly().waitFor();
            check(s.run(5,true)>=0&&s.closes==0,"waited for a game that is gone");
        }finally{holder.destroyForcibly();}
        GameState.forget(client);
    }

    /** A device, a game and a clock for one session. */
    private static final class Stage implements SessionWatch.Host {
        long now;
        int temperature=300,processor,heat,closes,players;
        boolean covered;
        /** While it is true, the helper beside the game counts on, as the real one does. */
        boolean counting;
        String line="",afterClose="end 60 60000 0 00000000";
        long answer=3000,asked=-1;
        final List<String> warnings=new ArrayList<>();
        final SessionWatch watch;
        Stage(boolean guard)throws IOException {GameState.forget(client);watch=new SessionWatch(this,guard);}
        public Vitals.Reading gauges(){
            Vitals.Reading r=reading(now,-1500000,temperature,heat);
            r.processor=processor;return r;
        }
        public GameState game(){
            try{
                if(asked>=0&&now-asked>=answer)line=afterClose;
                else if(counting)line="run "+now/10000*10+" 60000 2000";
                if(line.isEmpty())GameState.forget(client);else VitalsTest.game(line);
                return GameState.read(client);
            }catch(IOException e){throw new AssertionError(e);}
        }
        public int players(){return players;}
        public boolean covered(){return covered;}
        public void close(){closes++;asked=now;}
        public void warn(String text){warnings.add(text);}
        /** Lets time pass and returns the second in which the servers should stop, or -1. */
        long run(int seconds,boolean stop){
            for(int i=0;i<seconds;i++,now+=1000)if(watch.step(now,stop))return now/1000;
            return -1;
        }
    }
    private static void endings()throws Exception {
        // The player closes the game in its own menu. The servers follow by themselves.
        Stage s=new Stage(true);
        s.line="wait";check(s.run(30,false)==-1,"stopped while the game starts");
        s.line="run 1200 600000 4096";s.players=1;check(s.run(1200,false)==-1,"stopped in the middle of the game");
        s.line="end 1230 610000 0 00000000";
        check(s.run(30,false)>0&&s.closes==0&&s.watch.reason().equals("The game closed after 21 min")&&!s.watch.failed(),"end of the game: "+s.watch.reason());
        check(s.watch.game().equals("game 0.5 cores, 4.0 GB"),"cost "+s.watch.game());

        // It is opened again right away. That is no end.
        s=new Stage(true);
        s.line="end 100 1 0 00000000";check(s.run(4,false)==-1,"too fast");
        s.line="wait";check(s.run(60,false)==-1,"stopped although a new game starts");

        // The player stops from this app or from the notification while the game runs.
        s=new Stage(true);
        s.counting=true;s.run(60,false);
        long begun=s.now/1000,ended=s.run(60,true);
        check(s.closes==1&&ended-begun<=5&&s.watch.reason().isEmpty()&&!s.watch.failed(),"closed first: "+(ended-begun)+" s");
        // It runs but does not close.
        s=new Stage(true);
        s.counting=true;s.answer=999999;s.run(60,false);
        begun=s.now/1000;ended=s.run(90,true);
        check(s.closes==1&&ended-begun>=24&&ended-begun<=28,"patience "+(ended-begun)+" s");
        // Winlator has frozen it, because this app lies over it: it cannot answer, and nothing is worth waiting for.
        s=new Stage(true);
        s.counting=true;s.run(60,false);s.covered=true;s.answer=999999;
        begun=s.now/1000;ended=s.run(90,true);
        check(s.closes==1&&ended-begun<=2,"waited "+(ended-begun)+" s for a frozen game");
        // The helper has stopped counting a while ago. Perhaps it was frozen until now, so it gets a moment.
        s=new Stage(true);
        s.line="run 60 60000 2000";s.players=1;s.answer=999999;s.run(60,false);
        begun=s.now/1000;ended=s.run(90,true);
        check(s.closes==1&&ended-begun>=7&&ended-begun<=10,"waited "+(ended-begun)+" s for a silent game");
        // Nothing is known about the game, or it is only starting: stop at once. The wish waits for it in the folder.
        for(String line:new String[]{"","wait"}){
            s=new Stage(true);s.line=line;s.run(20,false);s.answer=999999;
            begun=s.now/1000;ended=s.run(60,true);
            check(s.closes==1&&ended-begun<=2,"without a word from the game: "+s.closes+", "+(ended-begun)+" s");
        }
        // It has closed already: no wish that could hit the next one.
        s=new Stage(true);s.line="end 60 1 0 00000000";
        check(s.run(3,true)>=0&&s.closes==0,"a wish to a closed game");

        // A crash. Wine keeps the dead game open, so it has to be closed as well.
        s=new Stage(true);
        s.line="crash 40 40000 2000";s.afterClose="end 60 40000 0 00000001";
        check(s.run(60,false)>0&&s.closes==1&&s.watch.reason().equals("The game crashed after 40 s")&&s.watch.failed(),"crash: "+s.watch.reason());
        // It never came up.
        s=new Stage(true);
        s.line="none";check(s.run(60,false)>0&&s.closes==0&&s.watch.reason().equals("The game did not start")&&s.watch.failed(),"no start: "+s.watch.reason());

        // Nobody is there any more: the player has ended Winlator, and with it the helper.
        s=new Stage(true);
        s.players=1;s.counting=true;check(s.run(7200,false)==-1,"a player who only stands around");
        s.counting=false;s.players=0;begun=s.now/1000;ended=s.run(3600,false);
        check(Math.abs(ended-begun-SessionWatch.IDLE/1000)<=30&&s.watch.reason().equals("Nobody played for 15 min")&&!s.watch.failed(),"idle after "+(ended-begun)+" s: "+s.watch.reason());
        // The lid is closed, or another app is in front. The game waits, but not for hours.
        s=new Stage(true);
        s.players=1;s.counting=true;s.run(600,false);s.counting=false;s.answer=999999;
        begun=s.now/1000;ended=s.run(7200,false);
        check(ended-begun>=SessionWatch.STILL/1000-20&&ended-begun<=SessionWatch.STILL/1000+30&&s.closes==1&&s.watch.reason().equals("The game stood still for 30 min")&&!s.watch.failed(),"still after "+(ended-begun)+" s: "+s.watch.reason());
        // Nobody knows what a game does that has no helper, but its player is connected.
        s=new Stage(true);s.players=1;check(s.run(7200,false)==-1,"thrown out without a word from the game");
        // Without the helper it is the same. In the menus with a helper that counts, nobody is thrown out.
        s=new Stage(true);check(s.run(3600,false)>0,"never opened");
        s=new Stage(true);s.counting=true;check(s.run(7200,false)==-1,"thrown out of the menu");
    }
    /** The frame rate, as Wine prints it and Winlator keeps it, and what the busiest thread says about it. */
    private static void frames()throws Exception {
        File storage=Files.createTempDirectory("e4-frames").toFile(),logs=new File(storage,"Winlator/logs");
        try{
            long began=System.currentTimeMillis()-1000;
            FrameRate rate=new FrameRate(storage,"start",began);
            rate.look(true,false);check(rate.live().isEmpty()&&!rate.known()&&!FrameRate.on(storage,"start",began),"no folder");
            ProfileStore.mkdir(logs);
            File old=new File(logs,"start_2026-12-25_10-00-00.txt"),log=new File(logs,"start_2026-12-26_04-18-22.txt");
            line(old,60,20);check(old.setLastModified(began-60000),"date");
            line(new File(logs,"check_2026-12-26_05-00-00.txt"),60,20);line(new File(logs,"start_winlator_2026-12-26_05-00-00.txt"),60,20);
            rate.look(true,false);check(rate.live().isEmpty(),"another file: "+rate.live());
            // The first line covers the time before the first picture. Menus only count for the screen.
            write(log,"wine: something\n0118:trace:fps:win32u_vkQueuePresentKHR 0x1 @ approx 0.00fps, total 0.00fps\n");line(log,30.02,4);
            rate.look(false,false);check(rate.live().equals("30 FPS")&&!rate.known()&&FrameRate.on(storage,"start",began),"menu: "+rate.live());
            // A line that is only half there is read when it is complete.
            write(log,"0118:trace:fps:win32u_vkQueuePresentKHR 0x1 @ approx 2");rate.look(true,false);
            write(log,"5.00fps, total 29.00fps\n");rate.look(true,true);
            // The first one after the game was frozen is left out. Nobody could play in that time.
            check(rate.live().isEmpty()&&rate.stalls()==0,"after a gap "+rate.live());
            for(int i=0;i<30;i++){line(log,29.97,3);if(i%5==0)line(log,14,1);rate.look(true,false);}
            check(rate.known()&&Math.round(rate.usual())==30&&Math.round(rate.low())==14&&rate.summary().equals("30 FPS, slowest 5 %: 14"),rate.summary());
            // Without the time in the lines a stall only shows if no picture comes for a while, or fewer than one in a second.
            rate.look(true,false);line(log,29.97,2);rate.look(true,false);line(log,.4,1);line(log,29.97,2);rate.look(true,false);
            check(rate.stalls()==2&&rate.live().equals("30 FPS"),"stalls "+rate.stalls());
            // The game is opened once more in the same session.
            line(new File(logs,"start_2026-12-26_04-40-00.txt"),60,3);rate.look(true,false);
            check(rate.live().equals("60 FPS"),"new file "+rate.live());
            // Megabytes of something else must not cost anything, and what is in between is not missed.
            byte[] much=new byte[3<<20];Arrays.fill(much,(byte)'x');
            Files.write(new File(logs,"start_2026-12-26_04-40-00.txt").toPath(),much,StandardOpenOption.APPEND);
            write(new File(logs,"start_2026-12-26_04-40-00.txt"),"\n");line(new File(logs,"start_2026-12-26_04-40-00.txt"),20,10);rate.look(true,false);
            check(rate.live().equals("24 FPS"),"after much text "+rate.live());

            // As Wine prints it now, with the time in front. So the length of every turn is known.
            File timed=new File(logs,"start_2026-12-29_10-00-00.txt");
            rate=new FrameRate(storage,"start",began);
            double[] clock={3456.699};
            turn(timed,clock,0,0);
            // Half a minute in town, a fight for five seconds, an area that loads for twelve, and a hitch of 1.2 seconds.
            for(int i=0;i<20;i++)turn(timed,clock,1.51,30.1);
            for(int i=0;i<2;i++)turn(timed,clock,2.4,11.5);
            turn(timed,clock,12+1.5,.8);turn(timed,clock,1.5+1.2,17);
            for(int i=0;i<20;i++)turn(timed,clock,1.51,29.9);
            rate.look(true,false);
            check(rate.stalls()==2&&rate.summary().equals("30 FPS, slowest 5 %: 12 · stood still 2×, loading included"),"with the time: "+rate.summary());
            // Winlator froze it for a minute. That is neither a stall nor a slow time. The same without a lid is a stall.
            rate.look(true,true);turn(timed,clock,60,.5);turn(timed,clock,1.51,30);rate.look(true,false);
            check(rate.stalls()==2&&rate.live().equals("30 FPS"),"frozen: "+rate.stalls());
            rate.look(true,false);turn(timed,clock,60,.5);rate.look(true,false);
            check(rate.stalls()==3,"a long stall: "+rate.stalls());
            // In the menu nobody counts them. A clock that starts anew does not either.
            turn(timed,clock,8,2);rate.look(false,false);
            clock[0]=5;turn(timed,clock,0,30);turn(timed,clock,1.51,30);rate.look(true,false);
            check(rate.stalls()==3&&rate.live().equals("30 FPS"),"menu and clock: "+rate.stalls()+" "+rate.live());
        }finally{ProfileStore.remove(storage);}
        // Only from the world itself, and every line of the helper once.
        Stage s=new Stage(true);
        s.line="run 10 5000 2000";s.run(10,false);s.line="run 20 15000 2000 40";s.run(10,false);
        check(s.watch.thread()==-1&&!s.watch.playing(),"counted in the menu");
        s.players=1;s.line="run 30 25000 2000 90";s.run(10,false);s.line="run 40 35000 2000 100";s.run(30,false);
        check(s.watch.thread()==95&&s.watch.playing(),"busiest thread "+s.watch.thread());
        s.line="end 50 60000 0 c0000005";s.run(30,false);
        check(s.watch.thread()==95&&s.watch.failed(),"after the end "+s.watch.thread());
        String[][] cases={{"30","99","30","yes","careful","dx11",""},{"22","97","30","yes","careful","dx11","full speed"},{"22","97","30","no","careful","dx11","Vulkan"},{"22","97","30","no","careful","vulkan","Fast translation"},
            {"22","97","30","no","fast","vulkan","on already"},{"22","40","30","yes","careful","dx11","graphics chip"},{"22","75","30","yes","careful","dx11",""},{"22","","30","yes","careful","dx11",""},{"","97","30","yes","careful","dx11",""},
            {"45","97","0","yes","careful","dx11","full speed"}};
        List<String[]> all=new ArrayList<>(Arrays.asList(cases));
        // The game's own limit, as its menu has it. The lower of the two counts, and only a slower game has a reason.
        String mine="own limit of 30 FPS";
        all.addAll(Arrays.asList(new String[][]{{"30","50","60","yes","careful","dx11",mine,"30"},{"29","50","0","yes","careful","dx11",mine,"30"},{"22","50","60","yes","careful","dx11","graphics chip","30"},{"22","97","60","yes","careful","dx11","full speed","30"},
            {"30","50","60","yes","careful","dx11","graphics chip","60"},{"30","50","60","yes","careful","dx11","graphics chip","0"},{"30","50","60","yes","careful","dx11","",""},{"45","50","60","yes","careful","dx11","graphics chip","30"},
            {"40","50","40","yes","careful","dx11","","60"},{"30","50","30","yes","careful","dx11","","30"},{"30","99","30","yes","careful","dx11","","20"}}));
        for(String[] one:all){
            Map<String,String> row=new HashMap<>();
            String[] names={"fps","game_thread","limit","cool","translation","settings"};
            for(int i=0;i<names.length;i++)row.put(names[i],one[i]);
            if(one.length>7)row.put("game_limit",one[7]);
            String advice=SessionList.advice(row);
            check(one[6].isEmpty()?advice.isEmpty():advice.contains(one[6]),String.join(",",one)+": "+advice);
            row.put("screen_off","40");row.put("asleep","3");
            String both=SessionList.advice(row);
            check(both.startsWith(advice)&&both.endsWith("Quit the game before a longer break.")&&both.contains("\n")==!advice.isEmpty(),both);
        }
        for(String[] one:new String[][]{{"40","38"},{"40","charging"},{"9","0"},{"",""}}){
            Map<String,String> row=new HashMap<>();
            row.put("screen_off",one[0]);row.put("asleep",one[1]);
            check(SessionList.advice(row).isEmpty(),String.join(",",one)+": "+SessionList.advice(row));
        }
    }
    private static void line(File log,double rate,int times)throws IOException {
        for(int i=0;i<times;i++)write(log,String.format(Locale.US,"0118:trace:fps:win32u_vkQueuePresentKHR 0x1 @ approx %.2ffps, total 28.50fps\r\n",rate));
    }
    /** One turn of Wine's counter: how long it was, and how many pictures a second. */
    private static void turn(File log,double[] clock,double took,double rate)throws IOException {
        write(log,String.format(Locale.US,"%7.3f:0134:trace:fps:win32u_vkQueuePresentKHR 0x55db1223e300 @ approx %.2ffps, total 28.50fps\r\n",clock[0]+=took,rate));
    }
    private static void write(File file,String text)throws IOException {Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE,StandardOpenOption.APPEND);}

    /** The game server's own log, which grows while it is read. */
    private static void world()throws Exception {
        File log=new File(client,"gateway-1.log");
        WorldLog world=new WorldLog(log);
        world.look();check(world.players()==0,"no log");
        String[] parts={"10:00:00.000 [gateway] listening on 127.0.0.1:6112\n10:00:09.100 [gateway] CONNECT 127.0.0.1:50000 at 10:00:09.100\n10:00:09.200 [gateway] 127.0.0.1:500",
            "00 ticket 0x0000abcd: Someone \u2192 instance 1, 1_1_town\n",
            // Refused before it got in. The server never mentions its end.
            "10:00:20.000 [frames] slow frame 900: settle 0 ms\n10:00:30.000 [gateway] CONNECT 127.0.0.1:50001 at 10:00:30.000\n10:00:45.000 [gateway] 127.0.0.1:50001 opening handshake timed out; closing\n"
                +"10:01:00.000 [gateway] CONNECT 127.0.0.1:50002 at 10:01:00.000\n10:01:00.100 [gateway] 127.0.0.1:50002 ticket 0x0000abce: Someone \u2192 instance 2, 1_1_2\n",
            "10:01:00.500 [gateway] DISCONNECT 127.0.0.1:50000 total=1 after 51.4 s: area change\n"+new String(new char[100000]).replace('\0','x')+"\n",
            "10:05:00.000 [gateway] DISCONNECT 127.0.0.1:50002 total=1 after 240.0 s: ?\n"};
        int[] players={0,1,2,1,0};
        for(int i=0;i<parts.length;i++){
            Files.write(log.toPath(),parts[i].getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            world.look();world.look();
            check(world.players()==players[i],"players after part "+i+": "+world.players());
        }
        check(world.slow()==1&&world.troubles()==0,"slow steps "+world.slow());
        write(log,"10:06:00.000 [gateway] periodic save checkpoint failed: IOException: disk full\n");world.look();
        check(world.troubles()==1,"troubles "+world.troubles());
        Files.delete(log.toPath());
    }
    /** After the lid is closed the server gets the time for one more save. Nobody says that it has saved, but its database shows it. */
    private static void lid()throws Exception {
        File data=new File(client,"data"),wal=new File(data,"characters.db-wal"),all=new File(data,"characters.db");
        ProfileStore.mkdir(data);
        write(all,"all");write(wal,"old");
        LastSave last=new LastSave(data);
        check(!last.waiting()&&last.look(0,0)==null&&last.summary().isEmpty(),"before");
        // Seconds after the lid was closed: when something is written, when the server says that it failed, and what comes of it.
        Object[][] cases={{new int[]{9},new int[]{},11,"saved after 9 s"},{new int[]{4,5,6},new int[]{},8,"saved after 6 s"},{new int[]{},new int[]{},34,"nothing new to save"},
            {new int[]{12,27},new int[]{12},29,"saved after 27 s"},{new int[]{12},new int[]{13,28,43,58,73,88},90,"no save within 90 s"},{new int[]{},new int[]{14},90,"no save within 90 s"}};
        int failed=5;
        for(Object[] one:cases){
            last.begin(1000000);
            String end=null;
            for(int s=0;s<=100&&end==null;s++){
                int now=s;
                if(Arrays.stream((int[])one[0]).anyMatch(at->at==now)){write(wal,"more");check(wal.setLastModified(wal.lastModified()+1000),"date");}
                if(Arrays.stream((int[])one[1]).anyMatch(at->at==now))failed++;
                end=last.look(1000000+s*1000L,failed);
                check(last.waiting()==(end==null),"waiting");
                if(end!=null)check(end.equals(one[3])&&s==(int)one[2],end+" at "+s+" instead of "+one[3]);
            }
            check(end!=null,"no end");
        }
        check(last.summary().equals("lid closed 6×, saved 4×"),last.summary());
        last=new LastSave(data);
        last.begin(0);last.look(40000,0);
        check(last.summary().equals("lid closed 1×, saved each time"),last.summary());
    }
    private static void table()throws Exception {
        check(SessionList.read(client).isEmpty(),"no table yet");
        try{SessionList.note(client,"x");throw new AssertionError("noted nothing");}catch(IOException expected){}
        Map<String,String> row=new HashMap<>();
        row.put("date","2026-12-25 20:14");row.put("minutes","34");row.put("settings","dx11");row.put("cool","yes");row.put("watts","6.1");
        row.put("fps","29");row.put("fps_low","21");row.put("game_thread","88");
        row.put("battery_from","31");row.put("battery_to","39");row.put("game_cores","2.4");row.put("servers_percent","21");row.put("slow_steps","0");row.put("end","The game closed after 34 min");
        row.put("screen_off","35");row.put("asleep","34");
        SessionList.add(client,row);row.remove("screen_off");
        row.put("date","2026-12-26 09:00");row.put("settings","vulkan");row.put("cool","no");row.put("translation","fast");row.put("slow_steps","7");row.remove("watts");row.remove("fps");row.remove("game_thread");row.put("end","");
        SessionList.add(client,row);
        row.put("limit","40");row.put("game_limit","30");row.put("resolution","1280x720");row.put("fps","28");row.put("stalls","3");SessionList.add(client,row);
        check(SessionList.line(SessionList.read(client).get(2)).startsWith("2026-12-26 09:00 · 34 min · Vulkan, 1280 × 720, fast translation · 28 FPS, slowest 5 %: 21 · stood still 3×, loading included · limit 40 · the game's own limit 30 · "),SessionList.line(SessionList.read(client).get(2)));
        SessionList.note(client,"30 FPS in town, \"22\"\nin fights");
        List<Map<String,String>> rows=SessionList.read(client);
        check(rows.size()==3&&rows.get(2).get("note").startsWith("30 FPS in town; '22'"),"rows "+rows);
        rows.get(1).put("note","30 FPS in town; '22' in fights");
        // Letters that another program has saved its own way cost no row.
        File table=new File(ClientFolder.own(client),SessionList.NAME);
        Files.write(table.toPath(),new byte[]{(byte)0xe4,'\n'},StandardOpenOption.APPEND);
        SessionList.note(client,"still here");
        check(SessionList.read(client).size()==4,"rows lost: "+SessionList.read(client).size());
        // A table that cannot be read is left alone.
        byte[] all=Files.readAllBytes(table.toPath());
        Files.delete(table.toPath());ProfileStore.mkdir(table);
        try{SessionList.add(client,row);throw new AssertionError("written over an unreadable table");}catch(IOException expected){}
        check(table.isDirectory()&&SessionList.read(client).isEmpty(),"unreadable table");
        Files.delete(table.toPath());Files.write(table.toPath(),all);
        check(SessionList.line(rows.get(0)).equals("2026-12-25 20:14 · 34 min · DirectX 11, cool mode · 29 FPS, slowest 5 %: 21 · 6.1 W · battery 31 to 39 °C · game 2.4 cores · busiest thread 88% · servers 21% of a core · screen off for 35 min, asleep for 34 · The game closed after 34 min"),SessionList.line(rows.get(0)));
        check(SessionList.line(rows.get(1)).equals("2026-12-26 09:00 · 34 min · Vulkan, fast translation · battery 31 to 39 °C · game 2.4 cores · servers 21% of a core · server late 7× · 30 FPS in town; '22' in fights"),SessionList.line(rows.get(1)));
        // The table of another version, with a column less, one more and a broken line.
        File file=new File(ClientFolder.own(client),SessionList.NAME);
        Files.write(file.toPath(),"date,new,watts\n2026-01-01 10:00,1,5.0\n\n,,\n2026-01-02\n".getBytes(StandardCharsets.UTF_8));
        rows=SessionList.read(client);
        check(rows.size()==2&&rows.get(0).get("watts").equals("5.0")&&!rows.get(0).containsKey("new")&&SessionList.line(rows.get(1)).startsWith("2026-01-02 · game not opened"),"other version "+rows);
        for(int i=0;i<600;i++){row.put("minutes",String.valueOf(i));SessionList.add(client,row);}
        rows=SessionList.read(client);
        check(rows.size()==500&&rows.get(499).get("minutes").equals("599"),"length "+rows.size());
        Files.delete(file.toPath());
    }
    private static void heat()throws Exception {
        Stage s=new Stage(true);
        s.line="run 60 60000 2000";s.players=1;
        s.temperature=425;check(s.run(600,false)==-1&&s.warnings.isEmpty(),"warned too early");
        s.temperature=432;check(s.run(400,false)==-1&&s.warnings.size()==2&&s.warnings.get(0).contains("43 °C"),"warnings "+s.warnings);
        // One odd value is no reason.
        s.temperature=600;s.run(5,false);s.temperature=432;
        check(s.run(60,false)==-1&&s.closes==0,"one odd value");
        // Not two either.
        s.temperature=600;s.run(10,false);s.temperature=432;
        check(s.run(60,false)==-1&&s.closes==0,"two odd values");
        s.temperature=471;
        check(s.run(60,false)>0&&s.closes==1&&s.watch.reason().startsWith("The device got too hot, battery")&&!s.watch.failed(),"heat: "+s.watch.reason());
        // The processor slows down first, and that is worth a warning. Then it has to end.
        s=new Stage(true);
        s.counting=true;s.processor=94;check(s.run(300,false)==-1&&s.warnings.isEmpty(),"a warm processor is normal");
        s.processor=96;check(s.run(300,false)==-1&&s.warnings.size()==1&&s.warnings.get(0).contains("processor 96 °C"),"warnings "+s.warnings);
        s.processor=106;check(s.run(60,false)>0&&s.closes==1&&s.watch.reason().equals("The device got too hot, processor 106 °C. Let it cool down"),s.watch.reason());
        // Looking more often than usual does not make one odd value three.
        s=new Stage(true);
        s.line="wait";s.temperature=600;s.run(4,false);s.temperature=300;
        check(s.run(60,false)==-1&&s.closes==0&&s.warnings.isEmpty(),"one odd value at the start");
        // While the game is still starting: it has to close as well, and the player has to know.
        s=new Stage(true);
        s.line="wait";s.temperature=480;s.answer=999999;
        check(s.run(60,false)>0&&s.closes==1&&s.warnings.size()==1&&s.warnings.get(0).contains("close it now"),"heat at the start: "+s.closes+" "+s.warnings);
        // Android's own verdict counts too, first as a warning. The guard can be switched off.
        s=new Stage(true);
        s.counting=true;s.heat=2;check(s.run(120,false)==-1&&s.warnings.isEmpty(),"some throttling is normal");
        s.heat=3;check(s.run(120,false)==-1&&s.warnings.size()==1,"severe: "+s.warnings);
        for(boolean guard:new boolean[]{true,false}){
            s=new Stage(guard);
            s.line="run 60 60000 2000";s.heat=4;
            check(s.run(60,false)>0==guard&&s.warnings.isEmpty()!=guard,"critical, guard "+guard);
            check(s.watch.reason().equals(guard?"The device got too hot, heat state critical. Let it cool down":""),s.watch.reason());
        }
    }
    private static void sensors()throws Exception {
        File home=Files.createTempDirectory("e4-heat").toFile();
        try{
            check(new Thermometer(new File(home,"none")).read()==0&&new Thermometer(home).sensors()==0,"no sensors");
            // Type and value of each zone, as a Snapdragon has them.
            String[][] zones={{"battery","31000"},{"cpu-0-0-0","61000"},{"cpu-1-2-0","93000"},{"gpuss-0","70000"},{"cpuss-0","55000"},{"cpuss-1","67500"},{"cpuss-2","-273000"},{"pm8550","40000"}};
            for(int i=0;i<zones.length;i++){
                File zone=new File(home,"thermal_zone"+i);ProfileStore.mkdir(zone);
                Files.write(new File(zone,"type").toPath(),(zones[i][0]+"\n").getBytes());Files.write(new File(zone,"temp").toPath(),(zones[i][1]+"\n").getBytes());
            }
            Thermometer block=new Thermometer(home);
            check(block.sensors()==2&&block.read()==67,"block "+block.sensors()+", "+block.read());
            Files.write(new File(home,"thermal_zone4/temp").toPath(),"88".getBytes());
            check(block.read()==88,"whole degrees");
            // Without them the single cores count.
            for(int i=4;i<7;i++)ProfileStore.remove(new File(home,"thermal_zone"+i));
            check(block.read()==0&&new Thermometer(home).read()==93,"cores "+new Thermometer(home).read());
        }finally{ProfileStore.remove(home);}
    }
    private static void cores()throws Exception {
        File cpu=Files.createTempDirectory("e4-cpu").toFile();
        try{
            check(Cores.groups(new File(cpu,"none")).isEmpty()&&Cores.small(Cores.groups(cpu)).isEmpty(),"no groups");
            String[][] thor={{"policy0","0 1 2","2016000"},{"policy3","3 4 5 6","2803200"},{"policy7","7","3187200"}};
            for(String[] group:thor){
                File folder=new File(cpu,group[0]);ProfileStore.mkdir(folder);
                Files.write(new File(folder,"related_cpus").toPath(),(group[1]+"\n").getBytes());
                Files.write(new File(folder,"cpuinfo_max_freq").toPath(),(group[2]+"\n").getBytes());
            }
            check(Cores.groups(cpu).size()==3&&Cores.small(Cores.groups(cpu)).equals("0,1,2"),Cores.small(Cores.groups(cpu)));
            check(Cores.game(Cores.groups(cpu)).equals("3,4,5,6")&&Cores.more(Cores.groups(cpu)).equals("0,1,2,3,4,5,6"),"for the game: "+Cores.game(Cores.groups(cpu))+", more: "+Cores.more(Cores.groups(cpu)));
            check(Cores.others(Cores.groups(cpu),true).equals("ff full")&&Cores.others(Cores.groups(cpu),false).equals("78 cool"),"the other mode: "+Cores.others(Cores.groups(cpu),true)+", "+Cores.others(Cores.groups(cpu),false));
            check(Cores.all(Cores.groups(cpu)).equals("0,1,2,3,4,5,6,7"),"all: "+Cores.all(Cores.groups(cpu)));
            Files.write(new File(cpu,"policy0/related_cpus").toPath(),"0; rm -rf /\n".getBytes());
            check(Cores.groups(cpu).size()==2,"nonsense in a system file");
            ProfileStore.remove(new File(cpu,"policy3"));
            check(Cores.small(Cores.groups(cpu)).isEmpty()&&Cores.game(Cores.groups(cpu)).isEmpty()&&Cores.more(Cores.groups(cpu)).isEmpty()&&Cores.others(Cores.groups(cpu),true).isEmpty(),"a single kind of core");
            // Four small and four large ones, as many devices have them. Two large ones alone would be too few for the game.
            for(String[] two:new String[][]{{"0 1 2 3","4 5 6 7","0,1,2,3","4,5,6,7"},{"0 1 2 3 4 5","6 7","0,1,2,3,4,5",""}}){
                ProfileStore.remove(cpu);
                for(int i=0;i<2;i++){
                    File folder=new File(cpu,"policy"+i);ProfileStore.mkdir(folder);
                    Files.write(new File(folder,"related_cpus").toPath(),two[i].getBytes());
                    Files.write(new File(folder,"cpuinfo_max_freq").toPath(),String.valueOf(1800000+i*600000).getBytes());
                }
                check(Cores.small(Cores.groups(cpu)).equals(two[2])&&Cores.game(Cores.groups(cpu)).equals(two[3]),two[0]+" + "+two[1]+": "+Cores.game(Cores.groups(cpu)));
            }
        }finally{ProfileStore.remove(cpu);}
    }
    /** How many cores a program has that this thread starts. */
    private static int inherited()throws Exception {
        Process run=new ProcessBuilder("nproc").start();
        try(BufferedReader said=new BufferedReader(new InputStreamReader(run.getInputStream()))){return Integer.parseInt(said.readLine());}
    }
    /** One thread goes to a single core and back again. Those that run already do not follow it. */
    private static void pinned()throws Exception {
        Path threads=Paths.get("/proc/self/task");
        int thread=Integer.parseInt(Paths.get("/proc/thread-self").toRealPath().getFileName().toString()),all=inherited();
        String list="Cpus_allowed_list:",mine="";
        for(String line:Files.readAllLines(threads.resolve(thread+"/status")))if(line.startsWith(list))mine=line.substring(list.length()).trim();
        List<String> cores=new ArrayList<>();
        for(String range:mine.split(",")){
            String[] ends=range.split("-");
            for(int core=Integer.parseInt(ends[0]);core<64&&core<=Integer.parseInt(ends[ends.length-1]);core++)cores.add(""+core);
        }
        String first=cores.get(0);
        check(Cores.keep(thread,first)&&inherited()==1&&Cores.keep(thread,first),"not on core "+first);
        int others=0;
        try(DirectoryStream<Path> rest=Files.newDirectoryStream(threads)){
            for(Path one:rest)try{if(!one.endsWith(""+thread)&&Files.readAllLines(one.resolve("status")).contains(list+"\t"+mine))others++;}
                catch(IOException ended){}
        }
        check(others>0,"every thread moved");
        // No machine of these tests has such a core, so it stays where it is.
        check(!Cores.keep(thread,"63")&&inherited()==1,"a core that is not there");
        check(Cores.keep(thread,String.join(",",cores))&&inherited()==all,"has "+inherited()+" of "+all+" cores");
        check(!Cores.keep(1<<30,first),"a thread that is not there");
    }
    public static void main(String[] args)throws Exception {
        if(args.length>0){hold(args[0]);return;}
        client=Files.createTempDirectory("e4-vitals").toFile();
        try{
            measuring();states();lost();endings();frames();world();lid();table();heat();sensors();cores();pinned();
            System.out.println("Session watch passed: power, heat, every way a game ends, the server's log, the table of sessions, sensors and the kinds of cores");
        }finally{ProfileStore.remove(client);}
    }
}
