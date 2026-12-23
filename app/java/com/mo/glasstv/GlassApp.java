package com.mo.glasstv;

import android.app.Application;

/** Starts the phone-page server as soon as the process exists, not only when the home screen opens. */
public class GlassApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        EgyptTime.apply(this); // before anything reads the clock
        Ui.init(this);
        PhoneServer.start(this);
        Adhan.schedule(this);
        EgyptTime.syncSystem(this);
        Ui.io.execute(() -> Storage.auto(this)); // prune the poster cache once a day if it grew past its cap
    }
}
