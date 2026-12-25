package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** One line for each game session, as a table in the game folder. Shows what a change of the settings has brought. */
final class SessionList {
    static final String NAME="sessions.csv";
    private static final List<String> FIELDS=Arrays.asList("date","app","minutes","settings","limit","cool","translation","watts","processor_to","battery_from","battery_to","heat",
        "servers_percent","servers_mb","game_cores","game_mb","slow_steps","end","note");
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
        parts.add((settings.equals(Winlator.VULKAN)?"Vulkan":settings.equals(Winlator.DIRECTX)?"DirectX 11":settings.isEmpty()?"game not opened":"own settings")+("yes".equals(row.get("cool"))?", cool mode":"")
            +("fast".equals(row.get("translation"))?", fast translation":""));
        String limit=row.getOrDefault("limit","");
        if(!limit.isEmpty()&&!limit.equals("30"))parts.add(limit.equals("0")?"no limit":"limit "+limit);
        add(parts,row,"watts",""," W");
        add(parts,row,"processor_to","processor up to "," °C");
        if(!row.getOrDefault("battery_to","").isEmpty())parts.add("battery "+row.getOrDefault("battery_from","?")+" to "+row.get("battery_to")+" °C");
        add(parts,row,"game_cores","game "," cores");
        add(parts,row,"servers_percent","servers ","% of a core");
        if(!"0".equals(row.getOrDefault("slow_steps","0")))add(parts,row,"slow_steps","server late ","×");
        add(parts,row,"end","","");
        add(parts,row,"note","","");
        return String.join(" · ",parts);
    }
    private static void add(List<String> parts,Map<String,String> row,String name,String before,String after){
        String value=row.getOrDefault(name,"");
        if(!value.isEmpty())parts.add(before+value+after);
    }
}
