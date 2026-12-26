package com.winlator.cmod;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.widget.TextView;
import java.io.*;
import java.nio.file.Files;

/** Logs what the app hands over: the request, and every line of the shortcut file that it names. And the keys that reach it. */
public final class XServerDisplayActivity extends Activity {
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        String path=getIntent().getStringExtra("shortcut_path");
        Log.i("StandIn","container "+getIntent().getIntExtra("container_id",0)+", name "+getIntent().getStringExtra("shortcut_name")+", path "+path);
        // Winlator closes without a word when it does not have the container.
        if(getIntent().getIntExtra("container_id",0)!=1){finish();return;}
        try{for(String line:Files.readAllLines(new File(path).toPath()))Log.i("StandIn","| "+line);}
        catch(IOException|RuntimeException e){Log.i("StandIn","unreadable "+e);}
        TextView text=new TextView(this);text.setText("The game would run now");setContentView(text);
    }
    /** The real one ignores a second request too. It only comes to the front. */
    @Override protected void onNewIntent(android.content.Intent again){super.onNewIntent(again);Log.i("StandIn","in front again");}
    @Override public boolean onKeyDown(int code,KeyEvent event){Log.i("StandIn","key "+code);return super.onKeyDown(code,event);}
}
