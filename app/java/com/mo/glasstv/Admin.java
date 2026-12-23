package com.mo.glasstv;

import android.app.admin.DeviceAdminReceiver;

/** Device admin with only "force-lock", so Turn Off and the Sleep Timer can put the box to sleep (lockNow). */
public final class Admin extends DeviceAdminReceiver { }
