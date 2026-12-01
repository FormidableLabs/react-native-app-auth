package com.example;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;

/**
 * A browser for the instrumentation, in the test APK. RNAppAuthActivity opens it as it opens Chrome.
 * The URL it opens carries what to do in additional parameters of the request:
 * {@code rnaa_fake=stay} keeps it open, like a browser showing a consent page;
 * {@code rnaa_fake=result&rnaa_code=<n>} finishes with result code n, as an Auth Tab does, with the
 * redirect for the request's redirect_uri (or post_logout_redirect_uri) and state as its data, on
 * the path {@code rnaa_path} names if the request carries one;
 * {@code rnaa_fake=session-service&rnaa_enabled=<true|false>} turns SilentCustomTabsService on or
 * off and finishes. Only this package may change its own components; the shell may not.
 */
public class FakeBrowserActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Uri url = getIntent().getData();
        if (url != null && "session-service".equals(url.getQueryParameter("rnaa_fake"))) {
            boolean enabled = Boolean.parseBoolean(url.getQueryParameter("rnaa_enabled"));
            getPackageManager().setComponentEnabledSetting(new ComponentName(this, SilentCustomTabsService.class),
                    enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
            finish();
            return;
        }
        if (url == null || !"result".equals(url.getQueryParameter("rnaa_fake"))) return;
        int code = Integer.parseInt(url.getQueryParameter("rnaa_code"));
        String redirect = url.getQueryParameter("redirect_uri");
        if (redirect == null) redirect = url.getQueryParameter("post_logout_redirect_uri");
        Uri.Builder builder = Uri.parse(redirect).buildUpon();
        String path = url.getQueryParameter("rnaa_path");
        if (path != null) builder.path(path);
        Uri result = builder
                .appendQueryParameter("code", "fixture-code")
                .appendQueryParameter("state", url.getQueryParameter("state"))
                .build();
        setResult(code, code == RESULT_OK ? new Intent().setData(result) : null);
        finish();
    }
}
