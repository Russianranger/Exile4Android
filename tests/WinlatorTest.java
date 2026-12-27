package io.github.russianranger.exile4android;

import java.io.File;
import java.util.*;

/**
 * Reads the app's shortcuts the way Winlator does. With arguments it prints the resulting command, for a run under Wine.
 * With "prepare", a game folder and the settings it writes what the app writes before a start.
 */
public final class WinlatorTest {
    // The next five methods follow Winlator at 81e5321, MIT License, Copyright (c) 2023 BrunoSX: Shortcut, StringUtils,
    // FileUtils, ProcessHelper.splitCommand and XServerDisplayActivity.getWineStartCommand.
    private static String unescape(String path){
        return path.replaceAll("\\\\([^\\\\]+)","$1").replaceAll("\\\\([^\\\\]+)","$1").replaceAll("\\\\\\\\","\\\\").trim();
    }
    private static int cut(String path){return Math.max(path.lastIndexOf('/'),path.lastIndexOf('\\'));}
    private static String[] split(String command){
        List<String> result=new ArrayList<>();
        boolean quoted=false;
        String value="";
        for(int i=0;i<command.length();i++){
            char ch=command.charAt(i),next=i<command.length()-1?command.charAt(i+1):'\0';
            if(quoted){
                value+=ch;
                if(ch=='"'){quoted=false;result.add(value);value="";}
            }else if(ch=='"'){quoted=true;value+=ch;}
            else if(ch=='\\'&&next==' '){value+=' ';i++;}
            else if(ch==' '){if(!value.isEmpty()){result.add(value);value="";}}
            else{
                value+=ch;
                if(i==command.length()-1)result.add(value);
            }
        }
        return result.toArray(new String[0]);
    }
    private static int container(String shortcut){
        for(String line:shortcut.split("\n"))if(line.startsWith("container_id:"))return Integer.parseInt(line.split(":")[1].trim());
        return 0;
    }
    static String[] command(String shortcut){
        String exec="",section="";
        Map<String,String> extra=new HashMap<>();
        for(String line:shortcut.split("\n")){
            line=line.trim();
            if(line.isEmpty()||line.startsWith("#"))continue;
            if(line.startsWith("[")){section=line.substring(1,line.indexOf("]"));continue;}
            int index=line.indexOf("=");
            if(index==-1)continue;
            String key=line.substring(0,index),value=line.substring(index+1);
            if(section.equals("Desktop Entry")&&key.equals("Exec"))exec=value;
            if(section.equals("Extra Data"))extra.put(key,value);
        }
        String path=unescape(exec.substring(exec.lastIndexOf("wine ")+4)),arguments=extra.getOrDefault("execArgs","");
        arguments=arguments.isEmpty()?"":" "+arguments;
        String directory=path.substring(0,cut(path)),file=path.substring(cut(path)+1);
        int dot=file.lastIndexOf("."),space=dot!=-1?file.indexOf(" ",dot):-1;
        if(space!=-1){arguments=file.substring(space+1)+arguments;file=file.substring(0,space);}
        String start="winhandler.exe /dir "+directory.replace("\\","\\\\").replace(" ","\\ ")+" \""+file+"\""+arguments;
        return split("wine explorer /desktop=shell,1280x720 "+start);
    }

    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static Map<String,String> arguments(String text){return text.isEmpty()?Collections.emptyMap():Collections.singletonMap("execArgs",text);}
    private static void refused(String folder)throws Exception {
        try{Winlator.path(new File(folder),new File("/storage/emulated/0/Download"),new File("/storage/emulated/0"),'E');throw new AssertionError(folder+" accepted");}
        catch(Stop expected){check(expected.getMessage().startsWith("Rename"),expected.getMessage());}
    }
    public static void main(String[] args)throws Exception {
        File downloads=new File("/storage/emulated/0/Download"),storage=new File("/storage/emulated/0");
        if(args.length>0&&args[0].equals("prepare")){
            File game=new File(args[1]);
            Winlator.Assets assets=name->new java.io.FileInputStream("app/src/main/assets/"+name);
            String windows=Winlator.path(game,game.getParentFile(),new File("/none"),'E');
            Winlator.Choice choice=new Winlator.Choice(args[2],1,30,"",false);
            Winlator.prepare(assets,game,windows,choice);
            Winlator.check(assets,game,windows,choice,"1 cool");
            return;
        }
        if(args.length>0){
            String path=Winlator.path(new File(args[0]),new File(args[1]),new File("/none"),args[2].charAt(0));
            for(String part:command(Winlator.shortcut(path+args[3],args[4],1,arguments(args.length>5?args[5]:""))))System.out.println(part);
            return;
        }
        // Download is always D:. F: is Winlator's own drive for the internal storage, any other letter one that the player adds.
        String[][] places={{"/storage/emulated/0/Download/PoE","F","D:\\PoE"},{"/storage/emulated/0/Download/Games/Path of Exile","E","D:\\Games\\Path of Exile"},
            {"/storage/1234-ABCD/Games/Path of Exile (3.29.3c)","E","E:\\Path of Exile (3.29.3c)"},{"/storage/1234-ABCD/Games/PoE","F","F:\\PoE"},
            {"/storage/emulated/0/Downloads/PoE & more, v1.2","F","F:\\Downloads\\PoE & more, v1.2"},{"/storage/emulated/0/Downloads/PoE & more, v1.2","G","G:\\PoE & more, v1.2"},
            {"/storage/emulated/0/PoE","F","F:\\PoE"}};
        for(String[] place:places){
            String path=Winlator.path(new File(place[0]),downloads,storage,place[1].charAt(0));
            check(path.equals(place[2]),path);
            String shortcut=Winlator.shortcut(path,"Game.patched.exe",3,arguments("--patching-server 127.0.0.1:12995"));
            check(container(shortcut)==3,"container");
            check(Arrays.equals(command(shortcut),new String[]{"wine","explorer","/desktop=shell,1280x720","winhandler.exe","/dir",path.replace("\\","\\\\"),
                "\"Game.patched.exe\"","--patching-server","127.0.0.1:12995"}),Arrays.toString(command(shortcut)));
            String[] first=command(Winlator.shortcut(path+"\\"+ClientFolder.OWN,Winlator.FIRST,3,arguments("")));
            check(first[5].equals((path+"\\LocalExile").replace("\\","\\\\"))&&first[6].equals("\"start.cmd\"")&&first.length==7,Arrays.toString(first));
        }
        refused("/storage/emulated/0/Download/Pfad des Exils ü");
        refused("/storage/emulated/0/Download/wine games/PoE");
        System.out.println("Winlator shortcuts passed: spaces, brackets, drives, memory cards, arguments and refused names");
    }
}
