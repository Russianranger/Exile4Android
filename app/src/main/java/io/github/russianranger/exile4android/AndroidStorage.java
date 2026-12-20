package io.github.russianranger.exile4android;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.system.Os;
import android.system.OsConstants;
import java.io.*;
import java.util.UUID;

/** Disposable foundation data only. Refuse live account or game schemas. */
final class AndroidStorage implements ProfileStore.Storage {
    private static final String[] kinds={"auth","characters"};
    public void syncDirectory(File dir)throws Exception {
        FileDescriptor fd=Os.open(dir.getPath(),OsConstants.O_RDONLY|OsConstants.O_DIRECTORY,0);
        try{Os.fsync(fd);}finally{Os.close(fd);}
    }
    public void create(File directory,int step)throws Exception {
        String pair=UUID.randomUUID().toString();
        for(String kind:kinds){
            File f=new File(directory,kind+".db");
            try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(f,null)){
                db.enableWriteAheadLogging();
                db.execSQL("CREATE TABLE e4demo(pair TEXT PRIMARY KEY, role TEXT, step INTEGER, token INTEGER)");
                db.execSQL("INSERT INTO e4demo VALUES (?,?,?,?)",new Object[]{pair,kind,step,step*3+7});
                try(Cursor c=db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)",null)){
                    if(!c.moveToFirst()||c.getInt(0)!=0)throw new IOException("Busy WAL");
                }
                db.disableWriteAheadLogging();
            }
            if(new File(f+"-wal").length()!=0)throw new IOException("Unflushed WAL");
        }
    }
    public int inspect(File directory)throws Exception {
        String pair=null;int value=-1;
        for(String kind:kinds){
            File f=new File(directory,kind+".db");
            try(SQLiteDatabase db=SQLiteDatabase.openDatabase(f.getPath(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                    ignored->{ /* Never auto-delete or recreate a damaged profile. */ })){
                try(Cursor c=db.rawQuery("PRAGMA integrity_check(1)",null)){
                    if(!c.moveToFirst()||!"ok".equals(c.getString(0)))throw new IOException("SQLite integrity failed");
                }
                try(Cursor c=db.rawQuery("SELECT type,name FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' AND name <> 'android_metadata'",null)){
                    if(!c.moveToFirst()||!"table".equals(c.getString(0))||!"e4demo".equals(c.getString(1))||c.moveToNext())
                        throw new IOException("Not a foundation profile");
                }
                try(Cursor c=db.rawQuery("SELECT pair,role,step,token FROM e4demo LIMIT 2",null)){
                    if(!c.moveToFirst()||!kind.equals(c.getString(1)))throw new IOException("Invalid role");
                    String id=c.getString(0);int n=c.getInt(2);
                    if(id==null||!id.matches("[0-9a-f-]{36}")||c.getInt(3)!=n*3+7||c.moveToNext()||
                            (pair!=null&&(!id.equals(pair)||value!=n)))throw new IOException("Mismatched save pair");
                    value=n;pair=id;
                }
            }
        }
        return value;
    }
}
