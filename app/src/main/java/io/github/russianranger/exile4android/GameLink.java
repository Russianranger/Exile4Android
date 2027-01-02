package io.github.russianranger.exile4android;

import android.app.Service;
import android.content.*;
import android.os.*;

/**
 * The game's process from the outside. While the servers run, they hold on to this, so that Android does not take the game for
 * something that nobody needs. When they let go, or when Android has ended them, the game has to end too.
 */
public final class GameLink extends Service {
    private static Intent intent(Context context){return new Intent(context,GameLink.class);}
    static boolean hold(Context context,ServiceConnection connection){
        return context.bindService(intent(context),connection,BIND_AUTO_CREATE|BIND_IMPORTANT);
    }
    /** Lets a frozen game go on, so that it can hear that it should close. */
    static void thaw(Context context){
        try{context.startService(intent(context));}
        catch(IllegalStateException refused){/* Android has put this app to sleep, and the game with it. */}
    }
    @Override public IBinder onBind(Intent intent){return new Binder();}
    @Override public boolean onUnbind(Intent intent){GameScreen.leave();return false;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        GameScreen.freeze(false);
        stopSelf(id);
        return START_NOT_STICKY;
    }
}
