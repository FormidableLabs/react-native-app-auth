package com.example;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/**
 * A Custom Tabs service for FakeBrowserActivity that never connects, so a Trusted Web Activity launch
 * waits for its session until it times out. Disabled in the manifest: the instrumentation turns it on
 * through FakeBrowserActivity only for the case that needs the wait, since a Custom Tabs service
 * changes how browsers are chosen.
 */
public class SilentCustomTabsService extends Service {
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
