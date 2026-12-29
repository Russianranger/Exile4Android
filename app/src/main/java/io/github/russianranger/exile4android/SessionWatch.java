package io.github.russianranger.exile4android;

import java.util.Locale;

/**
 * Looks after a game session while the servers run: measures it, and decides when it should end. That is when the player
 * says so, when the game has closed or crashed, when nobody plays any more, and when the device gets too hot. A game that
 * still runs is asked to close first.
 */
final class SessionWatch {
    interface Host {
        Vitals.Reading gauges();
        /** What the small helper beside the game says. */
        GameState game();
        /** How many connections the game server has. */
        int players();
        /** Whether this app covers the game. Winlator freezes a game that is not in front. */
        boolean covered();
        /** Asks the game to close. */
        void close();
        /** Tells the player something that cannot wait until he looks at this app. */
        void warn(String text);
    }
    private static final long LOOK=5000,CLOSING=1000;
    /** How long the game gets to close itself. Without a sign from it for a while, it gets less. */
    private static final long PATIENCE=25000,BRIEF=8000;
    /** The helper counts on every ten seconds. After this long without a sign the game is frozen or gone. */
    private static final long SILENCE=25000;
    /** Ten seconds, and five until this looks again. */
    private static final long QUIET=16000;
    /** Between the end of the game and that of the servers. Enough to see what has happened. */
    private static final long GRACE=6000;
    /** So long the servers wait for a player. */
    static final long IDLE=15*60*1000;
    /**
     * And so long for a game that stands still, because another app is in front or the lid is closed. Time in which the
     * device sleeps does not count. Out in the wild the server pauses the world by itself, but in a town it goes on, and
     * afterwards the game has to catch up with all of that.
     */
    static final long STILL=30*60*1000;
    /** Between two warnings of the same kind. */
    private static final long REPEAT=5*60*1000;

    final Vitals vitals=new Vitals();
    private final Host host;
    private final boolean guard;
    private GameState game;
    private String sign="";
    private long looked=-1,measured=-1,closing=-1,over=-1,warned=-1,signed=-1,active=-1;
    private int memory,players,busy,counted;
    /** Why the session ends, if not because the player wanted it. */
    private String reason="";
    private boolean failed;

    /** @param guard whether heat ends a session */
    SessionWatch(Host host,boolean guard){this.host=host;this.guard=guard;game=host.game();}

    /**
     * Called about every second while the servers are up.
     *
     * @param now milliseconds that do not advance while the device sleeps
     * @param asked whether the player wants to save and stop
     * @return whether the servers should do that now
     */
    boolean step(long now,boolean asked){
        if(looked>=0&&now-looked<(asked||closing>=0||game.fresh()?CLOSING:LOOK))return false;
        looked=now;
        // Always at the same distance, or one odd value could count three times.
        if(measured<0||now-measured>=LOOK){measured=now;vitals.add(host.gauges());}
        game=host.game();
        memory=Math.max(memory,game.megabytes);
        String last=game.kind+game.seconds;
        if(!last.equals(sign)||signed<0){sign=last;signed=now;}
        boolean silent=now-signed>=SILENCE;
        players=host.players();
        // Every line once, and only those from the world itself.
        if(signed==now&&players>0&&game.runs()&&game.thread>=0){busy+=game.thread;counted++;}
        if(players>0||!silent||active<0)active=now;
        if(reason.isEmpty())judge(now);
        if(!asked&&reason.isEmpty())return false;
        // It has closed, or it did not start.
        if(over()&&!game.runs())return true;
        if(closing<0){closing=now;host.close();}
        // Without a word from the game nobody knows whether there is one. It reads the wish as soon as it can, also when it
        // is frozen now. Its progress is safe on the server.
        return !game.runs()||host.covered()||now-closing>=(silent?BRIEF:PATIENCE);
    }
    /** Whether the game has ended. If only its helper is gone, the player is still connected. */
    private boolean over(){return game.over()&&!(game.gone&&players>0);}
    private void judge(long now){
        if(guard&&vitals.tooHot()){
            reason="The device got too hot, "+Vitals.cause(vitals.last())+". Let it cool down";
            host.warn(game.runs()?"Too hot. The game is being closed, and your progress saved."
                :"Too hot. Your progress is being saved. If the game is still open, close it now.");
        }else if(guard&&vitals.warm()&&(warned<0||now-warned>=REPEAT)){
            warned=now;
            host.warn("It is getting hot: "+vitals.live()+". Time for a break. With a battery at "+Vitals.STOP+" °C or a processor at "+Vitals.CRITICAL_CORE+" °C the game is closed and saved.");
        }
        if(over()){
            if(over<0)over=now;
            if(now-over>=GRACE&&reason.isEmpty()&&closing<0){reason=game.end();failed=game.failed();}
        }else over=-1;
        if(now-active>=IDLE&&reason.isEmpty())reason="Nobody played for "+IDLE/60000+" min";
        if(game.runs()&&now-signed>=STILL&&reason.isEmpty())reason="The game stood still for "+STILL/60000+" min";
    }
    /** Whether the helper has been silent for longer than usual. It stands still together with the game when Winlator is not in front. */
    boolean quiet(long now){return now-signed>=QUIET;}
    /** Whether the game is being closed at the moment. */
    boolean closing(){return closing>=0;}
    /** For the player, after the servers have stopped, or empty if it was his own wish. */
    String reason(){return reason;}
    /** Whether the game itself went wrong. */
    boolean failed(){return failed;}
    /** What the game cost, or empty. */
    String game(){return game.cost().isEmpty()?"":String.format(Locale.US,"game %.1f cores, %.1f GB",game.cores(),memory/1024d);}
    GameState state(){return game;}
    int memory(){return memory;}
    /** Whether a character is in the world. */
    boolean playing(){return players>0;}
    /** How much of one core the game's busiest thread has used during play, in percent, or -1. */
    int thread(){return counted==0?-1:busy/counted;}
}
