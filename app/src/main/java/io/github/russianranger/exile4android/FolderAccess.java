package io.github.russianranger.exile4android;

import android.content.*;
import android.net.Uri;
import android.os.*;
import android.os.storage.*;
import android.provider.*;
import android.system.Os;
import java.io.*;
import java.util.*;

/**
 * Android's side of the game folder: the permission to use it by its path, and the path behind the system's folder picker.
 * Follows LinkedClientFolders in the owner's AzeRRoth Multi app, which proved this way on the Thor.
 */
final class FolderAccess {
    static boolean granted(){return Environment.isExternalStorageManager();}
    /** Android's switch for this app, or the list of all apps where a device lacks the direct page. */
    static Intent settings(Context ctx,boolean list){
        return list?new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            :new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.fromParts("package",ctx.getPackageName(),null));
    }
    private static final String FILES="com.android.externalstorage.documents";
    /** The picker only names a folder. It gives no access of its own, and none is kept. */
    static File path(Context ctx,Uri tree)throws Stop {
        if(!granted())throw new Stop("Allow access to all files first.");
        if(tree==null||!FILES.equals(tree.getAuthority())||!DocumentsContract.isTreeUri(tree))
            throw new Stop("Choose a folder on this device or on its memory card. Folders of other apps cannot be used.");
        String id=DocumentsContract.getTreeDocumentId(tree);
        if(id==null||id.indexOf(':')<1)throw new Stop("Android did not say where this folder is. Choose it again.");
        File folder=find(ctx,id);
        if(folder==null)throw new Stop("This memory card is not available. Insert it and choose the folder again.");
        return folder;
    }
    /** Where a document lies that the player has just made with the picker, or null if that is no place on this device. */
    static File document(Context ctx,Uri document){
        if(!FILES.equals(document.getAuthority()))return null;
        String id=DocumentsContract.getDocumentId(document);
        return id==null||id.indexOf(':')<1?null:find(ctx,id);
    }
    /** Where a file lies that the player has picked. The app can go on with it later only by its path. */
    static File file(Context ctx,Uri document)throws Stop {
        if(!granted())throw new Stop("Allow access to all files first.");
        File place=document(ctx,document);
        // The system's lists of downloads and of recent files name no place. But an open file has one.
        if(place==null)try(ParcelFileDescriptor open=ctx.getContentResolver().openFileDescriptor(document,"r")){
            String path=Os.readlink("/proc/self/fd/"+open.getFd());
            // The system itself reaches the same storages in other ways.
            place=new File(path.replaceFirst("^/data/media/","/storage/emulated/").replaceFirst("^/mnt/(?:media_rw|(?:user|pass_through|installer|androidwritable)/[0-9]+)/","/storage/"));
            if(place.length()!=open.getStatSize())place=null;
        }catch(Exception unknown){place=null;}
        if(place==null||!place.isFile())throw new Stop("Android does not say where this file is. Open the menu of the file picker, choose the memory card or the internal storage there, and then the file.");
        return place;
    }
    /** Where a game can go without any more questions: Download, which Winlator reaches by itself, and the memory cards. */
    static List<File> places(Context ctx){
        List<File> found=new ArrayList<>();
        for(StorageVolume volume:ctx.getSystemService(StorageManager.class).getStorageVolumes()){
            File root=volume.getDirectory();
            if(root==null||!Environment.MEDIA_MOUNTED.equals(volume.getState()))continue;
            if(volume.isPrimary())found.add(0,new File(root,Environment.DIRECTORY_DOWNLOADS));else found.add(root);
        }
        return found;
    }
    /** Where the picker should begin for a large file: on a memory card if there is one, or else in Download. */
    static Uri card(Context ctx){
        for(StorageVolume volume:ctx.getSystemService(StorageManager.class).getStorageVolumes())
            if(!volume.isPrimary()&&volume.getUuid()!=null&&volume.getDirectory()!=null)return DocumentsContract.buildDocumentUri(FILES,volume.getUuid()+":");
        return DocumentsContract.buildDocumentUri(FILES,"primary:"+Environment.DIRECTORY_DOWNLOADS);
    }
    /** Whether a document is on the same storage as the game. The system's list of downloads is on the internal one. */
    static boolean beside(Context ctx,Uri document,File client){
        StorageManager all=ctx.getSystemService(StorageManager.class);
        File place=document(ctx,document);
        StorageVolume game=all.getStorageVolume(client);
        if(place!=null)return game!=null&&game.equals(all.getStorageVolume(place));
        return String.valueOf(document.getAuthority()).startsWith("com.android.providers.")&&game!=null&&game.isPrimary();
    }
    /** Where the picker should begin for a copy that is safe from the loss of the game: another storage, or else Documents. */
    static Uri elsewhere(Context ctx,File client){
        StorageManager all=ctx.getSystemService(StorageManager.class);
        StorageVolume game=client==null?null:all.getStorageVolume(client);
        for(StorageVolume volume:all.getStorageVolumes())
            if(!volume.isPrimary()&&!volume.equals(game)&&volume.getUuid()!=null&&volume.getDirectory()!=null)return DocumentsContract.buildDocumentUri(FILES,volume.getUuid()+":");
        return DocumentsContract.buildDocumentUri(FILES,"primary:"+Environment.DIRECTORY_DOCUMENTS);
    }
    /** @param id such as "primary:Games/PoE", as the system names places on its storages */
    private static File find(Context ctx,String id){
        int colon=id.indexOf(':');
        String name=id.substring(0,colon),relative=id.substring(colon+1);
        boolean documents=name.equals("home"),primary=documents||name.equals("primary");
        for(StorageVolume volume:ctx.getSystemService(StorageManager.class).getStorageVolumes()){
            if(primary?!volume.isPrimary():!name.equalsIgnoreCase(volume.getUuid()))continue;
            File root=volume.getDirectory();
            if(root==null)break;
            try{
                root=root.getCanonicalFile();
                File base=documents?new File(root,Environment.DIRECTORY_DOCUMENTS):root;
                File folder=(relative.isEmpty()?base:new File(base,relative)).getCanonicalFile();
                if(!folder.equals(root)&&!folder.getPath().startsWith(root.getPath()+"/"))break;
                return folder;
            }catch(IOException gone){break;}
        }
        return null;
    }
    /** Such as "SD card / Games / PoE". */
    static String label(Context ctx,File folder){
        StorageVolume volume=ctx.getSystemService(StorageManager.class).getStorageVolume(folder);
        File root=volume==null?null:volume.getDirectory();
        if(root==null||!folder.getPath().startsWith(root.getPath()))return folder.getPath();
        return volume.getDescription(ctx)+folder.getPath().substring(root.getPath().length()).replace("/"," / ");
    }
}
