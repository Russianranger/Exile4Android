package io.github.russianranger.exile4android;

import java.io.*;
import java.util.Collections;

/**
 * Asks the servers' own database program whether they could go on with a set of player databases. Android's is too old for
 * the kind of tables that the servers make.
 */
final class SaveCheck {
    /** Far more than it takes, also on the small cores of a busy device. */
    private static final long LIMIT=120000;

    /** Null if the databases in this folder are sound, or what is wrong with them. Throws if nobody can tell. Only reads. */
    static String of(Runner run,File folder,boolean allowFast)throws Exception {
        run.choose(allowFast,false);
        run.asset("server_session.sh");
        ProfileStore.mkdir(new File(run.work,"saves"));
        try{
            return follow(run.start("saves.log",Collections.emptyList(),Collections.singletonList(folder.getPath()+":/session/saves"),
                "/bin/bash","/session/server_session.sh","saves"),run.device);
        }finally{run.clear();}
    }
    static String follow(Guest guest,Runner.Device device)throws Exception {
        long end=device.now()+LIMIT;
        String[] said={""};
        try{
            int exit=guest.follow(()->{if(device.now()>end)throw new IOException("Save check timeout");},
                line->{if(line.startsWith("E4A:SAVES:"))said[0]=line.substring(10);});
            if(exit==0)switch(said[0]){
                case "OK":return null;
                case "DAMAGED":return "The database is damaged";
                case "TABLES":return "The tables of the servers are missing";
                case "NOBODY":return "There is no account in it";
                case "STRANGERS":return "Its characters belong to another account";
            }
        }finally{guest.stop(0);}
        throw new IOException("The saves could not be checked");
    }
}
