package com.mo.glasstv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Boot / app-update / manual wake: receiving it is enough, GlassApp already started the server. */
public class Wake extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        PhoneServer.start(c);
        // pointer test hook (adb: am broadcast -a com.mo.glasstv.WAKE --es ptr "dx,dy" | "c" | "w,N")
        String ptr = i.getStringExtra("ptr");
        if (ptr != null && HomeKeyService.inst != null) {
            String[] a = ptr.split(",");
            try {
                if ("c".equals(a[0])) HomeKeyService.inst.click();
                else if ("s".equals(a[0]) && a.length > 1) HomeKeyService.inst.scroll(Float.parseFloat(a[1]));
                else if ("f".equals(a[0])) HomeKeyService.inst.scrollEnd(a.length > 1 ? Float.parseFloat(a[1]) : 0);
                else if ("w".equals(a[0]) && a.length > 1) HomeKeyService.inst.wheel(Integer.parseInt(a[1]));
                else if (a.length > 1) HomeKeyService.inst.pointer(Float.parseFloat(a[0]), Float.parseFloat(a[1]));
            } catch (Exception ignored) { }
        }
    }
}
