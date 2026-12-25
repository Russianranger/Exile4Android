package io.github.russianranger.exile4android;

import android.content.*;
import android.net.Uri;
import android.os.Environment;
import android.os.storage.*;
import android.provider.*;
import java.io.*;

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
    /** The picker only names a folder. It gives no access of its own, and none is kept. */
    static File path(Context ctx,Uri tree)throws Stop {
        if(!granted())throw new Stop("Allow access to all files first.");
        if(tree==null||!"com.android.externalstorage.documents".equals(tree.getAuthority())||!DocumentsContract.isTreeUri(tree))
            throw new Stop("Choose a folder on this device or on its memory card. Folders of other apps cannot be used.");
        String id=DocumentsContract.getTreeDocumentId(tree);
        int colon=id==null?-1:id.indexOf(':');
        if(colon<1)throw new Stop("Android did not say where this folder is. Choose it again.");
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
        throw new Stop("This memory card is not available. Insert it and choose the folder again.");
    }
    /** Such as "SD card / Games / PoE". */
    static String label(Context ctx,File folder){
        StorageVolume volume=ctx.getSystemService(StorageManager.class).getStorageVolume(folder);
        File root=volume==null?null:volume.getDirectory();
        if(root==null||!folder.getPath().startsWith(root.getPath()))return folder.getPath();
        return volume.getDescription(ctx)+folder.getPath().substring(root.getPath().length()).replace("/"," / ");
    }
}
