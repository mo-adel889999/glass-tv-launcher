package com.mo.glasstv;

import android.service.dreams.DreamService;

/** Screensaver: the Scene backgrounds with the horizon cut-out in front, a centred glass clock and a slow depth sway. */
public class AmbientDream extends DreamService {
    @Override public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        Ui.init(this);
        setContentView(new Scene.Stage(this, 25_000));
    }
}
