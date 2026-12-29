package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** One line for each game session, as a table in the game folder. Shows what a change of the settings has brought. */
final class SessionList {
    static final String NAME="sessions.csv";
    private static final List<String> FIELDS=Arrays.asList("date","app","minutes","fps","fps_low","stalls","game_thread","settings","resolution","limit","game_limit","cool","translation","watts","processor_to","battery_from","battery_to","heat",
        "servers_percent","servers_mb","game_cores","game_mb","slow_steps","screen_off","asleep","end","note");
    private static final int ROWS=500;

    /** For the screen: the newest one last, or nothing while the table cannot be read. */
    static List<Map<String,String>> read(File client){
        try{return rows(client);}catch(IOException e){return new ArrayList<>();}
    }
    /** Unknown columns, for example of a later version, are left out. */
    private static List<Map<String,String>> rows(File client)throws IOException {
        List<Map<String,String>> rows=new ArrayList<>();
        if(!file(client).exists())return rows;
        // Another program may have saved it with letters of its own kind. That must not cost any row.
        try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(file(client)),StandardCharsets.UTF_8))){
            String line=in.readLine();
            if(line==null)return rows;
            String[] names=line.split(",",-1);
            while((line=in.readLine())!=null){
                String[] cells=line.split(",",-1);
                Map<String,String> row=new HashMap<>();
                for(int i=0;i<Math.min(cells.length,names.length);i++)if(FIELDS.contains(names[i]))row.put(names[i],cells[i]);
                if(!row.getOrDefault("date","").isEmpty())rows.add(row);
            }
        }
        return rows;
    }
    static void add(File client,Map<String,String> row)throws IOException {
        List<Map<String,String>> rows=rows(client);
        rows.add(row);
        write(client,rows.subList(Math.max(0,rows.size()-ROWS),rows.size()));
    }
    /** What the player has seen himself, such as the frame rate, goes to the newest session. */
    static void note(File client,String text)throws IOException {
        List<Map<String,String>> rows=rows(client);
        if(rows.isEmpty())throw new IOException("No session yet");
        rows.get(rows.size()-1).put("note",text);
        write(client,rows);
    }
    private static File file(File client){return new File(ClientFolder.own(client),NAME);}
    private static void write(File client,List<Map<String,String>> rows)throws IOException {
        StringBuilder text=new StringBuilder(String.join(",",FIELDS)).append('\n');
        for(Map<String,String> row:rows){
            List<String> cells=new ArrayList<>();
            // A table that every program reads, without quotes and their rules.
            for(String name:FIELDS)cells.add(row.getOrDefault(name,"").replaceAll("[\\r\\n\\t]+"," ").replace(',',';').replace('"','\'').trim());
            text.append(String.join(",",cells)).append('\n');
        }
        ProfileStore.mkdir(ClientFolder.own(client));
        File next=new File(ClientFolder.own(client),NAME+".new");
        try(FileOutputStream out=new FileOutputStream(next)){out.write(text.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
        Files.move(next.toPath(),file(client).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    /** One session for the screen. */
    static String line(Map<String,String> row){
        List<String> parts=new ArrayList<>();
        parts.add(row.get("date"));
        add(parts,row,"minutes",""," min");
        String settings=row.getOrDefault("settings","");
        parts.add((settings.equals(Winlator.VULKAN)?"Vulkan":settings.equals(Winlator.DIRECTX)?"DirectX 11":settings.isEmpty()?"game not opened":"own settings")
            +(row.getOrDefault("resolution","").isEmpty()?"":", "+row.get("resolution").replace("x"," × "))+("yes".equals(row.get("cool"))?", cool mode":"")
            +("fast".equals(row.get("translation"))?", fast translation":""));
        if(!row.getOrDefault("fps","").isEmpty())parts.add(FrameRate.text(row.get("fps"),row.getOrDefault("fps_low","?")));
        if(number(row,"stalls")>0)parts.add("stood still "+row.get("stalls")+"×, loading included");
        String limit=row.getOrDefault("limit","");
        if(!limit.isEmpty()&&!limit.equals("30"))parts.add(limit.equals("0")?"no limit":"limit "+limit);
        int own=number(row,"game_limit");
        if(own>0&&(limit.equals("0")||own<number(row,"limit")))parts.add("the game's own limit "+own);
        add(parts,row,"watts",""," W");
        add(parts,row,"processor_to","processor up to "," °C");
        if(!row.getOrDefault("battery_to","").isEmpty())parts.add("battery "+row.getOrDefault("battery_from","?")+" to "+row.get("battery_to")+" °C");
        add(parts,row,"game_cores","game "," cores");
        add(parts,row,"game_thread","busiest thread ","%");
        add(parts,row,"servers_percent","servers ","% of a core");
        if(!"0".equals(row.getOrDefault("slow_steps","0")))add(parts,row,"slow_steps","server late ","×");
        if(number(row,"screen_off")>0)parts.add("screen off for "+row.get("screen_off")+" min, "+(number(row,"asleep")<0?"charging":"asleep for "+row.get("asleep")));
        add(parts,row,"end","","");
        add(parts,row,"note","","");
        return String.join(" · ",parts);
    }
    /** What to do better next time, or empty. */
    static String advice(Map<String,String> row){
        int dark=number(row,"screen_off"),asleep=number(row,"asleep");
        String awake=dark>=10&&asleep>=0&&asleep<dark/2?"The device stayed awake most of the time while its screen was off. That costs power, and the sound of the game can be the reason. Quit the game before a longer break.":"";
        return (faster(row)+"\n"+awake).trim();
    }
    /**
     * What to try for more pictures, or empty while the frame rate is good or nobody knows it. A game whose busiest thread
     * fills its core waits for the processor. If that thread has time to spare, it waits for the graphics chip.
     */
    private static String faster(Map<String,String> row){
        int fps=number(row,"fps"),thread=number(row,"game_thread"),limit=number(row,"limit"),own=number(row,"game_limit");
        if(fps<=0||limit<0)return "";
        int wanted=limit==0?60:limit;
        // The game has a limit in its own menu, and the lower one counts. If it was faster than that, the number is an old one.
        if(own>0&&own<wanted&&fps<=own*1.07){
            if(fps>=own*.93)return "The game's own limit of "+own+" FPS keeps it there, and not this device. It is in the game's menu, under Graphics.";
            wanted=own;
        }
        if(fps>=wanted*.93)return "";
        // Nobody knows the game's own limit. It is 30 at first, and then this is no sign of a weak chip.
        if(own<0&&fps>=28&&fps<=32)return "";
        if(thread>=85)return "The processor holds the game back: its busiest thread needs a core almost for itself. "
            +("yes".equals(row.get("cool"))?"Try full speed, under Setup.":Winlator.DIRECTX.equals(row.get("settings"))?"Vulkan instead of DirectX 11 may leave it more time."
                :"fast".equals(row.get("translation"))?"All that helps against it is on already.":"Fast translation, under Setup, may help a little.");
        if(thread>=0&&thread<65)return "The graphics chip seems to hold the game back. Try the other renderer on the Play page, or a lower resolution in the game's menu.";
        return "";
    }
    private static int number(Map<String,String> row,String name){
        String value=row.getOrDefault(name,"");
        return value.matches("[0-9]{1,6}")?Integer.parseInt(value):-1;
    }
    private static void add(List<String> parts,Map<String,String> row,String name,String before,String after){
        String value=row.getOrDefault(name,"");
        if(!value.isEmpty())parts.add(before+value+after);
    }
}
