package com.example;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;

import androidx.browser.auth.AuthTabIntent;
import androidx.browser.customtabs.CustomTabsClient;
import androidx.browser.customtabs.CustomTabsIntent;
import androidx.browser.customtabs.CustomTabsService;
import androidx.browser.customtabs.CustomTabsServiceConnection;
import androidx.browser.customtabs.TrustedWebUtils;

import com.facebook.react.bridge.BridgeReactContext;
import com.facebook.react.bridge.JavaOnlyMap;
import com.facebook.react.bridge.Promise;
import com.facebook.react.bridge.ReadableMap;
import com.rnappauth.RNAppAuthActivity;
import com.rnappauth.RNAppAuthModule;
import com.rnappauth.browser.AuthTabRedirect;
import com.rnappauth.browser.AwaitedRedirect;
import com.rnappauth.browser.BrowserLaunch;
import com.rnappauth.browser.BrowserPath;
import com.rnappauth.browser.BrowserResultSink;
import com.rnappauth.browser.RedirectParsing;
import com.rnappauth.flow.Delivery;
import com.rnappauth.flow.FlowKind;
import com.rnappauth.flow.LaunchFailure;
import com.rnappauth.flow.RedirectOutcome;
import com.rnappauth.recovery.RecoveryStash;

import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import net.openid.appauth.AuthorizationManagementActivity;
import net.openid.appauth.AuthorizationRequest;
import net.openid.appauth.AuthorizationServiceConfiguration;
import net.openid.appauth.AuthorizationServiceDiscovery;
import net.openid.appauth.ResponseTypeValues;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * The browser step and process-death recovery on a device, against the library's own activities:
 * real launch Intents to RNAppAuthActivity, redirects through RNAppAuthRedirectActivity, the Auth
 * Tab launcher's results, saved state across a recreation, the process-wide BrowserResultSink and
 * its stash, and real token requests to a loopback endpoint.
 *
 * Flows the module starts open Chrome from a host activity of the app; checks that start
 * RNAppAuthActivity directly open {@link FakeBrowserActivity} from the test APK instead. The
 * live-flow races of 9.x run as JVM tests (RecoveryTest in the library) against the same core.
 * Each check message starts with its case label, a letter (a)–(p) or a number, which the
 * section headers below name.
 */
public class RNAppAuthRecoveryInstrumentation extends Instrumentation {
    private static final String VERIFIER = "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG";
    private static final String ISSUER = "https://issuer.fixture.example";
    private static final String REDIRECT = "io.identityserver.demo:/oauthredirect";
    private static final String LOGOUT_REDIRECT = "io.identityserver.demo:/logout";
    private static final String LEGACY_RECEIVER = "net.openid.appauth.RedirectUriReceiverActivity";
    private static final String RECEIVER = "com.rnappauth.RNAppAuthRedirectActivity";
    private static final String FAKE_BROWSER = "com.example.test";
    private static final String CHROME = "com.android.chrome";
    private static final String MANAGEMENT = "net.openid.appauth.AuthorizationManagementActivity";

    private final BrowserResultSink sink = BrowserResultSink.Companion.getProcess();
    private final RecoveryStash<Delivery> stash = sink.getStash();
    private final Map<RNAppAuthModule, BridgeReactContext> contexts = Collections.synchronizedMap(new HashMap<>());
    private final ActivityLog activities = new ActivityLog();
    private Activity host;
    private int passed;
    private int skipped;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            // Instrumentation.start() races Application.onCreate(), which initializes React Native JNI.
            waitForIdleSync();
            ((Application) getTargetContext().getApplicationContext()).registerActivityLifecycleCallbacks(activities);
            runTests();
            String skips = skipped == 0 ? "" : skipped + " cases skipped on the unmigrated manifest.\n";
            result.putString("stream", "\n" + skips + "All " + passed + " Android recovery cases passed.\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("stream", "\nFAIL: " + android.util.Log.getStackTraceString(error) + "\n");
            finish(Activity.RESULT_CANCELED, result);
        } finally {
            if (host != null) runOnMainSync(host::finish);
        }
    }

    private void runTests() throws Exception {
        // The flows the module starts expect a Chrome with Auth Tab (137 or later) on the emulator. API 24-28
        // images ship without Chrome: those flows open the system's Custom Tabs fallback, and the Auth Tab
        // cases run against the fake browser only.
        boolean authTabChrome = CustomTabsClient.isAuthTabSupported(getTargetContext(), "com.android.chrome");
        if (Build.VERSION.SDK_INT >= 29) {
            check(authTabChrome, "f Chrome supports Auth Tab");
        } else {
            skip("f Chrome supports Auth Tab (API " + Build.VERSION.SDK_INT + ", supported=" + authTabChrome + ")");
        }

        boolean legacy = receivers().contains(LEGACY_RECEIVER);
        // CLEAR_TASK: a task an interrupted run left behind would take the intent without a new host.
        host = startActivitySync(new Intent(getTargetContext(), com.facebook.react.devsupport.DevSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        waitForIdleSync();

        if (legacy) {
            legacyReceiverRejects();
        } else {
            check(receivers().equals(Collections.singletonList(RECEIVER)), "g the migrated manifest sends the redirect to RNAppAuthRedirectActivity only");
            liveFlows();
            cancelThenAuthorize();
            claimsReachTheBrowser();
        }
        appAuthManagementActivity();
        if (!legacy) trustedWebActivity();
        authTabRedirects();
        // Before savedState(): its locale changes recreate the host, which the module flows open from.
        abandoned();
        relaunched();
        datalessRedirect();
        recoveredRedirectToAnotherPath();
        // The recreation is modelled with a per-app locale change, which needs API 33.
        if (Build.VERSION.SDK_INT >= 33) {
            savedState();
        } else {
            skip("b, c saved state across a recreation (per-app locales need API 33)");
        }
        authTabResults();
        recovery();
    }

    // ---- (g): the legacy AppAuth receiver is rejected ----

    private void legacyReceiverRejects() throws Exception {
        RNAppAuthModule module = module();
        int created = activities.created.size();
        Result rejected = authorize(module, "fixture-state", false);
        rejected.waitForSettlement();
        check("configuration_error".equals(rejected.error) && rejected.message.contains(RECEIVER) &&
                rejected.message.contains("tools:node=\"replace\"") && activities.created.size() == created,
                "g the legacy receiver rejects configuration_error with the fix, and no activity starts");
        String[] needsTheMigration = {"a", "7", "8", "d", "reload"};
        for (String name : needsTheMigration) skip(name + " needs the migrated manifest");
        module.invalidate();
    }

    // ---- (a), 7, 8, (d), reload: flows the module starts, in Chrome ----

    private void liveFlows() throws Exception {
        clearStash();
        RNAppAuthModule module = module();
        Result live = authorize(module, "live-state", true);
        RNAppAuthActivity browser = awaitBrowser();
        check(resume(module, true, null, "basic", null, null).await() == null, "7 recovery cannot steal a live authorization");
        redirect("live-state", "fixture-code");
        Object code = live.await();
        check(live.settlements.get() == 1 && "fixture-code".equals(((ReadableMap) code).getString("authorizationCode")) &&
                activities.awaitDestroyed(browser), "a a redirect to RNAppAuthRedirectActivity reaches RNAppAuthActivity and settles once");
        check(!stash.getHasPending() && resume(module, true, null, "basic", null, null).await() == null,
                "8 a live result settles once and leaves nothing to claim");

        malformedTokenReplyLive(module);

        Result wrongState = authorize(module, "sent-state", true);
        RNAppAuthActivity wrongStateBrowser = awaitBrowser();
        int received = activities.receivers.get();
        redirect("other-state", "fixture-code");
        check(waitFor(() -> activities.receivers.get() > received) && waitForQuiet(() -> wrongState.settlements.get() == 0) &&
                        !activities.destroyed.contains(wrongStateBrowser),
                "b a redirect with another state is dropped by the receiver: the live flow and its browser stay");
        redirect("sent-state", "sent-code");
        check("sent-code".equals(((ReadableMap) wrongState.await()).getString("authorizationCode")) && wrongState.settlements.get() == 1,
                "b the flow then settles with its own redirect");

        Result otherPath = authorize(module, "path-state", true);
        RNAppAuthActivity otherPathBrowser = awaitBrowser();
        int receivedOtherPath = activities.receivers.get();
        startRedirect(Uri.parse("io.identityserver.demo:/elsewhere").buildUpon().appendQueryParameter("code", "elsewhere-code")
                .appendQueryParameter("state", "path-state").build());
        check(waitFor(() -> activities.receivers.get() > receivedOtherPath) && waitForQuiet(() -> otherPath.settlements.get() == 0) &&
                        !activities.destroyed.contains(otherPathBrowser),
                "r a redirect with the flow's state to another path is dropped by the receiver: the flow and its browser stay");
        redirect("path-state", "path-code");
        check("path-code".equals(((ReadableMap) otherPath.await()).getString("authorizationCode")) && otherPath.settlements.get() == 1,
                "r the flow then settles with its own redirect");

        // A late redirect of a cancelled sign-in, an OAuth error in it, while the next one waits.
        Result earlier = authorize(module, "earlier-state", true);
        awaitBrowser();
        Result cancelEarlier = new Result();
        module.cancel(cancelEarlier.promise);
        earlier.waitForSettlement();
        Result next = authorize(module, "next-state", true);
        if (!waitFor(() -> opened("next-state"))) throw new AssertionError("The next browser did not open");
        int receivedLate = activities.receivers.get();
        startRedirect(Uri.parse(REDIRECT).buildUpon().appendQueryParameter("error", "access_denied")
                .appendQueryParameter("state", "earlier-state").build());
        check(Boolean.TRUE.equals(cancelEarlier.await()) && "flow_cancelled".equals(earlier.error) &&
                        waitFor(() -> activities.receivers.get() > receivedLate) && waitForQuiet(() -> next.settlements.get() == 0) &&
                        opened("next-state"),
                "n the cancelled sign-in's late redirect leaves the next sign-in and its browser waiting");
        redirect("next-state", "next-code");
        check("next-code".equals(((ReadableMap) next.await()).getString("authorizationCode")) && next.settlements.get() == 1 &&
                        waitFor(this::noBrowserStep),
                "n the next sign-in then settles once with its own redirect");
        activities.skipCreated();

        // A logout whose provider sends no state back. The receiver drops a state-less redirect to
        // another path and passes on the one to the logout's redirect URL, which rejects at once.
        Result logout = logout(module, LOGOUT_REDIRECT);
        RNAppAuthActivity logoutBrowser = awaitBrowser();
        int receivedElsewhere = activities.receivers.get();
        startRedirect(Uri.parse("io.identityserver.demo:/elsewhere"));
        check(waitFor(() -> activities.receivers.get() > receivedElsewhere) && waitForQuiet(() -> logout.settlements.get() == 0) &&
                        !activities.destroyed.contains(logoutBrowser),
                "q a redirect with no state to another path is dropped: the logout and its browser stay");
        startRedirect(Uri.parse(LOGOUT_REDIRECT));
        logout.waitForSettlement();
        check("end_session_failed".equals(logout.error) && logout.settlements.get() == 1 &&
                        activities.awaitDestroyed(logoutBrowser) && waitFor(this::noBrowserStep),
                "q a logout redirect with no state rejects end_session_failed and ends the browser step");

        int resumed = activities.hostResumes.get();
        Result cancelled = authorize(module, "cancel-state", true);
        RNAppAuthActivity cancelledBrowser = awaitBrowser();
        Result cancel = new Result();
        module.cancel(cancel.promise);
        cancelled.waitForSettlement();
        check(Boolean.TRUE.equals(cancel.await()) && "flow_cancelled".equals(cancelled.error) &&
                activities.awaitDestroyed(cancelledBrowser) && waitFor(() -> activities.hostResumes.get() > resumed),
                "d cancel() settles, closes the browser and the app is in front");
        redirect("cancel-state", "late-code");
        RNAppAuthActivity late = activities.awaitNewBrowser();
        check(activities.awaitDestroyed(late) && !stash.getHasPending() && resume(module, true, null, "basic", null, null).await() == null,
                "d a redirect after cancel() is delivered nowhere");

        // A JS reload while the browser is open: the module goes away; the next one claims the result.
        Result lost = authorize(module, "reload-state", true);
        awaitBrowser();
        module.invalidate();
        redirect("reload-state", "reload-code");
        waitFor(stash::getHasPending);
        RNAppAuthModule reloaded = module();
        ReadableMap recovered = (ReadableMap) resume(reloaded, true, null, "basic", null, null).await();
        check(lost.settlements.get() == 0 && "reload-code".equals(recovered.getString("authorizationCode")) &&
                resume(reloaded, true, null, "basic", null, null).await() == null,
                "a result after a JS reload is claimed once by the new module");
        reloaded.invalidate();
    }

    private Result authorize(RNAppAuthModule module, String state, boolean skip) {
        return authorize(module, state, skip, REDIRECT, false);
    }

    private Result authorize(RNAppAuthModule module, String state, boolean skip, String redirectUrl, boolean authTab) {
        return authorize(module, state, skip, redirectUrl, authTab, false);
    }

    private Result authorize(RNAppAuthModule module, String state, boolean skip, String redirectUrl, boolean authTab, boolean trustedWebActivity) {
        return authorize(module, state, skip, redirectUrl, authTab, trustedWebActivity, JavaOnlyMap.of("state", state));
    }

    private Result authorize(RNAppAuthModule module, String state, boolean skip, String redirectUrl, boolean authTab, boolean trustedWebActivity,
                             JavaOnlyMap additionalParameters) {
        JavaOnlyMap request = JavaOnlyMap.of(
                "androidTrustedWebActivity", trustedWebActivity,
                "serviceConfiguration", JavaOnlyMap.of(
                        "authorizationEndpoint", "http://127.0.0.1:9/authorize",
                        "tokenEndpoint", "http://127.0.0.1:9/token"),
                "clientId", "fixture-client",
                "redirectUrl", redirectUrl,
                "androidUseAuthTab", authTab,
                "scopes", com.facebook.react.bridge.JavaOnlyArray.of("profile"),
                "additionalParameters", additionalParameters,
                "dangerouslyAllowInsecureHttpRequests", true,
                "usePKCE", true,
                "useNonce", true,
                "clientAuthMethod", "basic",
                "skipCodeExchange", skip);
        Result result = new Result();
        module.authorize(request, result.promise);
        return result;
    }

    // ---- 22-24: a malformed token reply rejects through AppAuth's callback, and a retry works ----

    private void malformedTokenReplyLive(RNAppAuthModule module) throws Exception {
        try (TokenEndpoint bad = new TokenEndpoint("{\"access_token\":\"\",\"token_type\":\"Bearer\"}")) {
            Result live = exchange(module, "bad-reply-state", bad.port());
            awaitBrowser();
            redirect("bad-reply-state", "bad-reply-code");
            live.waitForSettlement();
            check("token_exchange_failed".equals(live.error) && "The token response has no valid access_token".equals(live.message) &&
                            live.settlements.get() == 1 && bad.requests.get() == 1,
                    "22 a code exchange with an empty access_token rejects token_exchange_failed, naming the field");
        }
        try (TokenEndpoint bad = new TokenEndpoint(400, "{\"access_token\":\"\",\"token_type\":\"Bearer\"}")) {
            Result live = exchange(module, "bad-status-state", bad.port());
            awaitBrowser();
            redirect("bad-status-state", "bad-status-code");
            live.waitForSettlement();
            check("token_exchange_failed".equals(live.error) && "HTTP status 400".equals(live.message) &&
                            live.settlements.get() == 1 && bad.requests.get() == 1,
                    "22 a code exchange answered 400 without an OAuth error rejects token_exchange_failed with the status");
        }
        try (TokenEndpoint good = new TokenEndpoint(false)) {
            Result retry = exchange(module, "good-reply-state", good.port());
            awaitBrowser();
            redirect("good-reply-state", "good-reply-code");
            check("fixture-access-token".equals(((ReadableMap) retry.await()).getString("accessToken")),
                    "22 the app stays responsive: the next code exchange resolves");
        }
    }

    private void malformedTokenRepliesRecoveredAndRefresh() throws Exception {
        try (TokenEndpoint bad = new TokenEndpoint("{\"access_token\":null,\"token_type\":\"Bearer\"}")) {
            seed(redirect(fixtureConfiguration(bad.port()), true, null));
            Result failed = resume(module(), false, null, "basic", null, null);
            failed.waitForSettlement();
            check("token_exchange_failed".equals(failed.error) && "The token response has no valid access_token".equals(failed.message) &&
                            failed.settlements.get() == 1, "23 a resumed exchange with a null access_token rejects token_exchange_failed");
        }
        try (TokenEndpoint bad = new TokenEndpoint(500, "{\"access_token\":\"\",\"token_type\":\"Bearer\"}")) {
            seed(redirect(fixtureConfiguration(bad.port()), true, null));
            Result failed = resume(module(), false, null, "basic", null, null);
            failed.waitForSettlement();
            check("token_exchange_failed".equals(failed.error) && "HTTP status 500".equals(failed.message) &&
                            failed.settlements.get() == 1, "23 a resumed exchange answered 500 rejects token_exchange_failed with the status");
        }
        try (TokenEndpoint good = new TokenEndpoint("{\"access_token\":\"fixture-access-token\",\"token_type\":\"Bearer\",\"refresh_token\":null}")) {
            seed(redirect(fixtureConfiguration(good.port()), true, null));
            ReadableMap tokens = (ReadableMap) resume(module(), false, null, "basic", null, null).await();
            check("fixture-access-token".equals(tokens.getString("accessToken")) && !tokens.hasKey("refreshToken"),
                    "23 the next resumed exchange resolves, and a null refresh_token counts as absent");
        }
        RNAppAuthModule refresher = module();
        try (TokenEndpoint bad = new TokenEndpoint("{\"access_token\":\"fixture-access-token\",\"token_type\":\"Bearer\",\"id_token\":\"\"}")) {
            Result failed = refresh(refresher, bad.port());
            failed.waitForSettlement();
            check("token_refresh_failed".equals(failed.error) && "The token response has no valid id_token".equals(failed.message) &&
                            failed.settlements.get() == 1, "24 a refresh with an empty id_token rejects token_refresh_failed");
        }
        try (TokenEndpoint bad = new TokenEndpoint(400, "{\"access_token\":\"\",\"token_type\":\"Bearer\"}")) {
            Result failed = refresh(refresher, bad.port());
            failed.waitForSettlement();
            check("token_refresh_failed".equals(failed.error) && "HTTP status 400".equals(failed.message) &&
                            failed.settlements.get() == 1, "24 a refresh answered 400 without an OAuth error rejects token_refresh_failed with the status");
        }
        try (TokenEndpoint good = new TokenEndpoint(false)) {
            ReadableMap tokens = (ReadableMap) refresh(refresher, good.port()).await();
            check("fixture-access-token".equals(tokens.getString("accessToken")), "24 the next refresh resolves");
        }
    }

    // ---- 25: a registration reply AppAuth would drop without a callback settles the call ----

    private void malformedRegistrationReply() throws Exception {
        RNAppAuthModule registrar = module();
        try (TokenEndpoint bad = new TokenEndpoint("{\"client_id\":\"fixture-client\",\"client_secret\":\"fixture-secret\"}")) {
            Result failed = register(registrar, bad.port());
            failed.waitForSettlement();
            check("registration_failed".equals(failed.error) &&
                            "The registration response has no valid client_secret_expires_at".equals(failed.message) &&
                            failed.settlements.get() == 1,
                    "25 a registration reply with client_secret and no expiry rejects registration_failed once");
        }
        try (TokenEndpoint good = new TokenEndpoint(
                "{\"client_id\":\"fixture-client\",\"client_secret\":\"fixture-secret\",\"client_secret_expires_at\":0}")) {
            ReadableMap registered = (ReadableMap) register(registrar, good.port()).await();
            check("fixture-client".equals(registered.getString("clientId")), "25 the next registration, with an expiry of 0, resolves");
        }
    }

    private Result register(RNAppAuthModule module, int port) {
        JavaOnlyMap request = JavaOnlyMap.of(
                "serviceConfiguration", JavaOnlyMap.of(
                        "authorizationEndpoint", "http://127.0.0.1:9/authorize",
                        "tokenEndpoint", "http://127.0.0.1:9/token",
                        "registrationEndpoint", "http://127.0.0.1:" + port + "/register"),
                "redirectUrls", com.facebook.react.bridge.JavaOnlyArray.of(REDIRECT),
                "dangerouslyAllowInsecureHttpRequests", true);
        Result result = new Result();
        module.registerClient(request, result.promise);
        return result;
    }

    /** An authorization whose code the flow exchanges at the token endpoint on [port]. */
    private Result exchange(RNAppAuthModule module, String state, int port) {
        JavaOnlyMap request = JavaOnlyMap.of(
                "serviceConfiguration", JavaOnlyMap.of(
                        "authorizationEndpoint", "http://127.0.0.1:9/authorize",
                        "tokenEndpoint", "http://127.0.0.1:" + port + "/token"),
                "clientId", "fixture-client",
                "redirectUrl", REDIRECT,
                "scopes", com.facebook.react.bridge.JavaOnlyArray.of("profile"),
                "additionalParameters", JavaOnlyMap.of("state", state),
                "dangerouslyAllowInsecureHttpRequests", true,
                "usePKCE", true,
                "clientAuthMethod", "basic",
                "skipCodeExchange", false);
        Result result = new Result();
        module.authorize(request, result.promise);
        return result;
    }

    private Result refresh(RNAppAuthModule module, int port) {
        JavaOnlyMap request = JavaOnlyMap.of(
                "serviceConfiguration", JavaOnlyMap.of(
                        "authorizationEndpoint", "http://127.0.0.1:9/authorize",
                        "tokenEndpoint", "http://127.0.0.1:" + port + "/token"),
                "clientId", "fixture-client",
                "redirectUrl", REDIRECT,
                "refreshToken", "fixture-refresh-token",
                "scopes", com.facebook.react.bridge.JavaOnlyArray.of("profile"),
                "additionalParameters", JavaOnlyMap.of(),
                "dangerouslyAllowInsecureHttpRequests", true,
                "clientAuthMethod", "basic");
        Result result = new Result();
        module.refresh(request, result.promise);
        return result;
    }

    private Result logout(RNAppAuthModule module, String postLogoutRedirectUrl) {
        JavaOnlyMap request = JavaOnlyMap.of(
                "serviceConfiguration", JavaOnlyMap.of(
                        "authorizationEndpoint", "http://127.0.0.1:9/authorize",
                        "tokenEndpoint", "http://127.0.0.1:9/token",
                        "endSessionEndpoint", "http://127.0.0.1:9/logout"),
                "idToken", "fixture-id-token",
                "postLogoutRedirectUrl", postLogoutRedirectUrl,
                "androidUseAuthTab", false,
                "dangerouslyAllowInsecureHttpRequests", true);
        Result result = new Result();
        module.logout(request, result.promise);
        return result;
    }

    /** The RNAppAuthActivity of the flow just started, once the browser above it has opened. */
    private RNAppAuthActivity awaitBrowser() throws Exception {
        RNAppAuthActivity activity = activities.awaitNewBrowser();
        if (!waitFor(() -> activities.stopped.contains(activity))) throw new AssertionError("The browser did not open");
        return activity;
    }

    /** What the browser does on the Custom Tabs path: a VIEW intent for the redirect. */
    private void redirect(String state, String code) {
        startRedirect(Uri.parse(REDIRECT).buildUpon().appendQueryParameter("code", code).appendQueryParameter("state", state).build());
    }

    private void startRedirect(Uri uri) {
        // Addressed to our receiver: the unmigrated demo also declares AppAuth's for the same scheme.
        getTargetContext().startActivity(new Intent(Intent.ACTION_VIEW, uri)
                .setClassName(getTargetContext(), RECEIVER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    // ---- (b), (c): saved state, a recreated activity, and the stash ----

    /**
     * A recreated RNAppAuthActivity, as after process death: the system recreates it from its saved
     * state when the redirect brings it back, and delivers the redirect as a new intent. Modelled
     * with a per-app locale change while the browser covers the activity: the activity does not
     * handle that configuration change, so it is relaunched (saved state, new instance) when the
     * redirect makes it visible again. The module is gone too, so nothing listens on the sink.
     * (Activity.recreate() is no model: the new instance resumes at once, without the redirect.)
     */
    private void savedState() throws Exception {
        String app = getTargetContext().getPackageName();
        try {
            clearStash();
            Recorder recorder = new Recorder();
            AuthorizationRequest sent = request(fixtureConfiguration(9), "saved-state", "stay", null);
            RNAppAuthActivity first = launch(sent, BrowserPath.CustomTabs, recorder);
            check(recorder.presented.size() == 1 && waitFor(() -> activities.stopped.contains(first)),
                    "b RNAppAuthActivity opens the browser once and reports it");
            sink.stopListening(recorder);
            shell("cmd locale set-app-locales " + app + " --locales fr-FR");
            redirect("saved-state", "saved-code");
            RNAppAuthActivity recreated = activities.awaitNewBrowser();
            boolean stashed = waitFor(stash::getHasPending);
            check(recreated != first && activities.restored.contains(recreated) && stashed &&
                            activities.awaitDestroyed(recreated) && recorder.deliveries.isEmpty() && activities.created.size() == activities.seen(),
                    "c the activity recreated from its saved state takes the redirect and delivers into the stash when no module listens " +
                            "[restored=" + activities.restored.contains(recreated) + ", stashed=" + stashed + "]");
            RNAppAuthModule module = module();
            ReadableMap claimed = (ReadableMap) resume(module, true, null, "basic", null, null).await();
            check("saved-code".equals(claimed.getString("authorizationCode")) && "saved-state".equals(claimed.getString("state")) &&
                    sent.codeVerifier.equals(claimed.getString("codeVerifier")),
                    "b the redirect is validated against the saved request");
            check(resume(module, true, null, "basic", null, null).await() == null, "c a second claim is null");

            clearStash();
            shell("cmd locale set-app-locales " + app);
            RNAppAuthActivity mismatched = launch(request(fixtureConfiguration(9), "saved-state", "stay", null), BrowserPath.CustomTabs, recorder);
            waitFor(() -> activities.stopped.contains(mismatched));
            sink.stopListening(recorder);
            shell("cmd locale set-app-locales " + app + " --locales fr-FR");
            redirect("forged-state", "forged-code");
            RNAppAuthActivity again = activities.awaitNewBrowser();
            waitFor(stash::getHasPending);
            Result rejected = resume(module(), true, null, "basic", null, null);
            rejected.waitForSettlement();
            check(activities.restored.contains(again) && "authentication_error".equals(rejected.error),
                    "b a redirect whose state is not the saved request's is rejected on recovery");
        } finally {
            shell("cmd locale set-app-locales " + app);
        }
    }

    private RNAppAuthActivity launch(AuthorizationRequest request, BrowserPath path) throws Exception {
        getTargetContext().startActivity(launchIntent(request, path).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        return activities.awaitNewBrowser();
    }

    /** What BrowserLauncher starts for [request]: RNAppAuthActivity with the launch, in the fake browser. */
    private Intent launchIntent(AuthorizationRequest request, BrowserPath path) {
        BrowserLaunch launch = new BrowserLaunch(FlowKind.Authorize, request.jsonSerializeString(), request.state, path,
                FAKE_BROWSER, true, false, false, path == BrowserPath.AuthTab ? AuthTabRedirect.Companion.of(REDIRECT) : null);
        return new Intent(getTargetContext(), RNAppAuthActivity.class).putExtras(launch.toBundle());
    }

    private RNAppAuthActivity launch(AuthorizationRequest request, BrowserPath path, Recorder recorder) throws Exception {
        sink.listen(recorder);
        RNAppAuthActivity activity = launch(request, path);
        if (!recorder.awaitPresented(request.state) || !awaitFakeBrowserInFront()) {
            throw new AssertionError("The fake browser did not open");
        }
        return activity;
    }

    /**
     * The fake browser is the resumed activity, so RNAppAuthActivity is covered as it is by a real
     * browser. Its process starts cold and can take seconds to draw; until then a recreated
     * RNAppAuthActivity would resume and read the empty screen as a closed browser.
     */
    private boolean awaitFakeBrowserInFront() throws Exception {
        return waitFor(() -> topResumed().contains("ActivityRecord{") &&
                topResumed().contains(FAKE_BROWSER + "/com.example.FakeBrowserActivity"));
    }

    private String topResumed() {
        for (String line : shell("dumpsys activity activities").split("\n")) {
            if (line.contains("topResumedActivity=")) return line;
            // Before API 29 there is no topResumedActivity; the resumed activity is the top one.
            if (Build.VERSION.SDK_INT < 29 && line.trim().startsWith("ResumedActivity:")) return line;
        }
        return "";
    }

    private String shell(String command) {
        try (java.io.InputStream input = new android.os.ParcelFileDescriptor.AutoCloseInputStream(
                getUiAutomation().executeShellCommand(command))) {
            // InputStream.readAllBytes() needs API 33.
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int read; (read = input.read(buffer)) != -1; ) bytes.write(buffer, 0, read);
            return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        } catch (java.io.IOException error) {
            throw new AssertionError(error);
        }
    }

    // ---- (l): the browser step crashes nothing ----

    private void authTabRedirects() throws Exception {
        clearStash();
        RNAppAuthModule module = module();
        int created = activities.created.size();
        Result rejected = authorize(module, "bad-redirect-state", false, "https:/cb", true);
        rejected.waitForSettlement();
        check("configuration_error".equals(rejected.error) && rejected.message.contains("https:/cb") &&
                activities.created.size() == created,
                "l an Auth Tab redirect without a host rejects configuration_error naming it, and no activity starts");
        module.invalidate();
    }

    // ---- (e): Auth Tab results through the launcher ----

    private void authTabResults() throws Exception {
        int[] codes = {AuthTabIntent.RESULT_OK, AuthTabIntent.RESULT_CANCELED, AuthTabIntent.RESULT_VERIFICATION_FAILED,
                AuthTabIntent.RESULT_VERIFICATION_TIMED_OUT, AuthTabIntent.RESULT_UNKNOWN_CODE, 42};
        String[] names = {"RESULT_OK with a redirect", "RESULT_CANCELED", "RESULT_VERIFICATION_FAILED",
                "RESULT_VERIFICATION_TIMED_OUT", "RESULT_UNKNOWN_CODE", "an unlisted code"};
        for (int i = 0; i < codes.length; i++) {
            clearStash();
            Recorder recorder = new Recorder();
            sink.listen(recorder);
            String state = "auth-tab-" + i;
            RNAppAuthActivity activity = launch(request(fixtureConfiguration(9), state, "result", codes[i]), BrowserPath.AuthTab);
            Delivery delivery = recorder.awaitDelivery();
            RedirectOutcome outcome = delivery.getOutcome();
            boolean expected;
            switch (codes[i]) {
                case AuthTabIntent.RESULT_OK:
                    RedirectOutcome.Redirect redirect = outcome instanceof RedirectOutcome.Redirect ? (RedirectOutcome.Redirect) outcome : null;
                    expected = redirect != null && redirect.getStateMatches() && state.equals(redirect.getState()) && delivery.getRecoverable();
                    break;
                case AuthTabIntent.RESULT_CANCELED:
                    expected = outcome instanceof RedirectOutcome.UserCancelled && !delivery.getRecoverable();
                    break;
                default:
                    expected = outcome instanceof RedirectOutcome.Failed && ((RedirectOutcome.Failed) outcome).getError().getCode() == null &&
                            (codes[i] != AuthTabIntent.RESULT_VERIFICATION_FAILED || ((RedirectOutcome.Failed) outcome).getError().getMessage().contains("VERIFICATION_FAILED")) &&
                            (codes[i] != AuthTabIntent.RESULT_VERIFICATION_TIMED_OUT || ((RedirectOutcome.Failed) outcome).getError().getMessage().contains("TIMED_OUT"));
            }
            check(expected && recorder.paths.get(state) == BrowserPath.AuthTab &&
                            activities.awaitDestroyed(activity) && waitForQuiet(() -> recorder.deliveries.size() == 1),
                    "e the Auth Tab launcher reports the Auth Tab path and delivers " + names[i] + " once");
            sink.stopListening(recorder);
        }

        // The tab has closed and its result is final: a redirect to another path of the scheme ends the
        // launch as closed, as one does on the Custom Tabs path.
        clearStash();
        Recorder recorder = new Recorder();
        sink.listen(recorder);
        String state = "auth-tab-other-path";
        AuthorizationRequest otherPath = request(fixtureConfiguration(9), state, "result", AuthTabIntent.RESULT_OK, "/elsewhere");
        RNAppAuthActivity activity = launch(otherPath, BrowserPath.AuthTab);
        recorder.awaitDelivery();
        check(cancelledFor(recorder.deliveries, state) && activities.awaitDestroyed(activity) &&
                        waitForQuiet(() -> recorder.deliveries.size() == 1) && !stash.getHasPending(),
                "e an Auth Tab RESULT_OK with a redirect to another path ends the launch as closed once, with nothing to claim");
        sink.stopListening(recorder);

        // A redirect URL that android.net.Uri reads but java.net.URI rejects: the launch's own redirect.
        clearStash();
        Recorder lenient = new Recorder();
        sink.listen(lenient);
        String lenientState = "auth-tab-bar-path";
        AuthorizationRequest bar = request(fixtureConfiguration(9), lenientState, "result", AuthTabIntent.RESULT_OK, null,
                "io.identityserver.demo:/cb|x");
        RNAppAuthActivity barActivity = launch(bar, BrowserPath.AuthTab);
        lenient.awaitDelivery();
        check(redirectFor(lenient.deliveries, lenientState) && activities.awaitDestroyed(barActivity) &&
                        waitForQuiet(() -> lenient.deliveries.size() == 1),
                "e an Auth Tab RESULT_OK to a redirect URL with a vertical bar in its path is the launch's own redirect");
        sink.stopListening(lenient);
    }

    // ---- (i): an instance finished before it settled settles on the way out ----

    private void abandoned() throws Exception {
        clearStash();
        Recorder recorder = new Recorder();
        RNAppAuthActivity shown = launch(request(fixtureConfiguration(9), "abandoned-state", "stay", null), BrowserPath.AuthTab, recorder);
        runOnMainSync(shown::finish);
        Delivery cancelled = recorder.awaitDelivery();
        check(cancelled.getOutcome() instanceof RedirectOutcome.UserCancelled && !cancelled.getRecoverable() &&
                        "abandoned-state".equals(cancelled.getLaunchState()) && activities.awaitDestroyed(shown) &&
                        waitForQuiet(() -> recorder.deliveries.size() == 1),
                "i an instance finished while the Auth Tab shows delivers user_cancelled once, not recoverable");
        sink.stopListening(recorder);
        closeFakeBrowser();

        Recorder waiting = new Recorder();
        RNAppAuthActivity first = launch(request(fixtureConfiguration(9), "recreated-state", "stay", null), BrowserPath.AuthTab, waiting);
        runOnMainSync(first::recreate);
        RNAppAuthActivity recreated = activities.awaitNewBrowser();
        check(activities.awaitDestroyed(first) && activities.restored.contains(recreated) && waitForQuiet(waiting.deliveries::isEmpty),
                "i recreate() while the Auth Tab shows delivers nothing");
        runOnMainSync(recreated::finish);
        Delivery afterRecreate = waiting.awaitDelivery();
        check(afterRecreate.getOutcome() instanceof RedirectOutcome.UserCancelled && "recreated-state".equals(afterRecreate.getLaunchState()) &&
                        waitForQuiet(() -> waiting.deliveries.size() == 1),
                "i the recreated instance still owns the launch: finished, it delivers user_cancelled once");
        sink.stopListening(waiting);
        closeFakeBrowser();

        Recorder unopened = new Recorder();
        sink.listen(unopened);
        activities.finishNextOnCreate = true;
        RNAppAuthActivity early = launch(request(fixtureConfiguration(9), "unopened-state", "stay", null), BrowserPath.AuthTab);
        check(activities.awaitDestroyed(early) && waitFor(() -> unopened.failed.contains("unopened-state")) &&
                        unopened.presented.isEmpty() && waitForQuiet(unopened.deliveries::isEmpty),
                "i an instance finished before the browser opened reports a launch failure, and delivers nothing");
        sink.stopListening(unopened);

        RNAppAuthModule module = module();
        Result result = authorize(module, "abandoned-module-state", false, REDIRECT, true);
        RNAppAuthActivity chrome = awaitBrowser();
        int resumed = activities.hostResumes.get();
        runOnMainSync(chrome::finish);
        result.waitForSettlement();
        check("user_cancelled".equals(result.error) && result.settlements.get() == 1,
                "i through the module: an instance finished while Chrome's Auth Tab shows rejects user_cancelled");
        // The Auth Tab outlives the activity that opened it; close it.
        shell("input keyevent KEYCODE_BACK");
        waitFor(() -> activities.hostResumes.get() > resumed);
        module.invalidate();
    }

    // ---- (j): a newer launch reaching a busy instance is never lost ----

    private void relaunched() throws Exception {
        clearStash();
        Recorder recorder = new Recorder();
        RNAppAuthActivity shown = launch(request(fixtureConfiguration(9), "older-state", "stay", null), BrowserPath.AuthTab, recorder);
        int created = activities.created.size();
        // singleTask: the newer launch clears the fake Auth Tab, whose RESULT_CANCELED is for the older one.
        getTargetContext().startActivity(launchIntent(request(fixtureConfiguration(9), "newer-state", "result", AuthTabIntent.RESULT_OK),
                BrowserPath.AuthTab).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        check(recorder.awaitPresented("newer-state") && redirectFor(recorder.awaitDelivery(), "newer-state") &&
                        activities.awaitDestroyed(shown) && waitForQuiet(() -> recorder.deliveries.size() == 1) &&
                        activities.created.size() == created,
                "j a newer launch replaces an instance whose Auth Tab shows: it opens, and only its own result is delivered");
        sink.stopListening(recorder);

        Recorder finishing = new Recorder();
        RNAppAuthActivity old = launch(request(fixtureConfiguration(9), "finishing-state", "stay", null), BrowserPath.AuthTab, finishing);
        Intent newer = launchIntent(request(fixtureConfiguration(9), "redispatched-state", "result", AuthTabIntent.RESULT_OK), BrowserPath.AuthTab);
        // The launch reaches the instance as a new intent after it started finishing.
        runOnMainSync(() -> {
            old.startActivity(newer);
            old.finish();
        });
        RNAppAuthActivity fresh = activities.awaitNewBrowser();
        check(fresh != old && finishing.awaitPresented("redispatched-state") &&
                        waitForQuiet(() -> finishing.deliveries.size() == 2) &&
                        cancelledFor(finishing.deliveries, "finishing-state") && redirectFor(finishing.deliveries, "redispatched-state") &&
                        activities.awaitDestroyed(old) && activities.awaitDestroyed(fresh),
                "j a launch that reaches an instance already finishing opens in a fresh instance; the old one settles only its own launch");
        sink.stopListening(finishing);
        closeFakeBrowser();
    }

    // ---- (k): the exported redirect receiver forwards only a redirect ----

    private void datalessRedirect() throws Exception {
        clearStash();
        Recorder recorder = new Recorder();
        RNAppAuthActivity waiting = launch(request(fixtureConfiguration(9), "dataless-state", "stay", null), BrowserPath.CustomTabs, recorder);
        check(recorder.paths.get("dataless-state") == BrowserPath.CustomTabs, "m a Custom Tab launch reports the Custom Tabs path when it opens");
        int received = activities.receivers.get();
        getTargetContext().startActivity(new Intent().setClassName(getTargetContext(), RECEIVER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        check(waitFor(() -> activities.receivers.get() > received) && awaitFakeBrowserInFront() &&
                        waitForQuiet(recorder.deliveries::isEmpty) && !activities.destroyed.contains(waiting),
                "k RNAppAuthRedirectActivity started without data forwards nothing: no delivery, and the launch still waits");
        redirect("dataless-state", "dataless-code");
        Delivery delivery = recorder.awaitDelivery();
        check(redirectFor(delivery, "dataless-state") && activities.awaitDestroyed(waiting) && waitForQuiet(() -> recorder.deliveries.size() == 1),
                "k the redirect with data then settles the launch once");
        sink.stopListening(recorder);
    }

    /**
     * With no flow (after process death) the receiver forwards every redirect. One with the launch's
     * state to another path has closed the browser, and ends the launch as closed: nothing to claim.
     */
    private void recoveredRedirectToAnotherPath() throws Exception {
        clearStash();
        Recorder recorder = new Recorder();
        RNAppAuthActivity waiting = launch(request(fixtureConfiguration(9), "recovered-path-state", "stay", null), BrowserPath.CustomTabs, recorder);
        startRedirect(Uri.parse("io.identityserver.demo:/elsewhere?code=elsewhere-code&state=recovered-path-state"));
        recorder.awaitDelivery();
        check(cancelledFor(recorder.deliveries, "recovered-path-state") && activities.awaitDestroyed(waiting) && !stash.getHasPending(),
                "r with no flow, a redirect with the launch's state to another path ends the launch as closed, with nothing to claim");
        sink.stopListening(recorder);
    }

    /** cancel() and then authorize() at once: the second flow opens and resolves, on each path. */
    private void cancelThenAuthorize() throws Exception {
        clearStash();
        RNAppAuthModule module = module();
        for (boolean authTab : new boolean[]{false, true}) {
            String path = authTab ? "Auth Tab" : "Custom Tabs";
            for (int run = 1; run <= 3; run++) {
                String older = "cancelled-" + run + "-" + authTab;
                String newer = "relaunched-" + run + "-" + authTab;
                Result first = authorize(module, older, true, REDIRECT, authTab);
                if (!waitFor(() -> opened(older))) throw new AssertionError("The first browser did not open");
                Result cancel = new Result();
                module.cancel(cancel.promise);
                Result second = authorize(module, newer, true, REDIRECT, authTab);
                boolean opened = waitFor(() -> opened(newer));
                if (opened) redirect(newer, "code-" + newer);
                Object code = opened ? second.await() : null;
                int resumed = activities.hostResumes.get();
                check(Boolean.TRUE.equals(cancel.await()) && "flow_cancelled".equals(first.error) && first.settlements.get() == 1 &&
                                code != null && ("code-" + newer).equals(((ReadableMap) code).getString("authorizationCode")) &&
                                second.settlements.get() == 1 &&
                                waitFor(() -> activities.hostResumes.get() > resumed || topResumed().contains(host.getComponentName().getClassName())),
                        "j " + path + " run " + run + ": cancel() then authorize() at once: the first rejects flow_cancelled, the second opens and resolves");
                waitFor(this::noBrowserStep);
            }
        }
        check(!stash.getHasPending(), "j nothing is left to claim after the cancelled and relaunched flows");
        activities.skipCreated();
        module.invalidate();
    }

    // ---- (o): Trusted Web Activity launches carry a Custom Tabs session ----

    private void trustedWebActivity() throws Exception {
        clearStash();
        boolean chromeService = CustomTabsClient.getPackageName(getTargetContext(), Collections.singletonList(CHROME), true) != null;
        // Holds the browser intents RNAppAuthActivity starts, so their extras can be read.
        List<Intent> intercepted = Collections.synchronizedList(new ArrayList<>());
        ActivityMonitor monitor = new ActivityMonitor() {
            @Override public ActivityResult onStartActivity(Intent intent) {
                if (!Intent.ACTION_VIEW.equals(intent.getAction()) || !(CHROME.equals(intent.getPackage()) || FAKE_BROWSER.equals(intent.getPackage()))) {
                    return null;
                }
                intercepted.add(intent);
                return new ActivityResult(Activity.RESULT_CANCELED, null);
            }
        };
        addMonitor(monitor);
        Recorder recorder = new Recorder();
        sink.listen(recorder);
        try {
            if (chromeService) {
                Intent sent = interceptedLaunch(trustedLaunch("twa-chrome-state", CHROME), intercepted, recorder);
                check(sent.getExtras() != null && sent.getExtras().getBinder(CustomTabsIntent.EXTRA_SESSION) != null &&
                                sent.getBooleanExtra(TrustedWebUtils.EXTRA_LAUNCH_AS_TRUSTED_WEB_ACTIVITY, false),
                        "o a Trusted Web Activity launch in Chrome carries a Custom Tabs session and the TWA flag");
            } else {
                skip("o a Trusted Web Activity launch in Chrome carries a Custom Tabs session (no Chrome Custom Tabs service)");
            }
            Intent fallback = interceptedLaunch(trustedLaunch("twa-fake-state", FAKE_BROWSER), intercepted, recorder);
            check(fallback.getExtras() == null || fallback.getExtras().getBinder(CustomTabsIntent.EXTRA_SESSION) == null,
                    "o a browser without a Custom Tabs service still opens, as a plain Custom Tab");
            if (chromeService) {
                warmedCustomTab(intercepted, recorder);
                staleWarmupCallbacks();
            } else {
                skip("t a Custom Tab opens on the warm-up's session (no Chrome Custom Tabs service)");
                skip("u a warm-up callback for a released or replaced binding offers no session (no Chrome Custom Tabs service)");
            }
            recreatedWhileBinding(intercepted, recorder);
        } finally {
            removeMonitor(monitor);
            sink.stopListening(recorder);
        }
        endedWhileBinding(false);
        endedWhileBinding(true);
        callbackWhileBinding();
        if (!chromeService) return;
        RNAppAuthModule module = module();
        Result signIn = authorize(module, "twa-flow-state", true, REDIRECT, false, true);
        if (!waitFor(() -> opened("twa-flow-state"))) throw new AssertionError("The TWA browser did not open");
        redirect("twa-flow-state", "twa-code");
        check("twa-code".equals(((ReadableMap) signIn.await()).getString("authorizationCode")) && signIn.settlements.get() == 1,
                "o a sign-in with androidTrustedWebActivity opens Chrome and completes");
        waitFor(this::noBrowserStep);
        activities.skipCreated();
        module.invalidate();
    }

    /**
     * A Trusted Web Activity launch recreated while it waits for the browser's Custom Tabs session
     * (rotation, say) opens the browser from the new instance. The fake browser's service never
     * connects, so the wait lasts until the session times out.
     */
    private void recreatedWhileBinding(List<Intent> intercepted, Recorder recorder) throws Exception {
        sessionService(true);
        try {
            BrowserLaunch launch = trustedLaunch("twa-recreated-state", FAKE_BROWSER);
            int before = intercepted.size();
            activities.skipCreated();
            getTargetContext().startActivity(new Intent(getTargetContext(), RNAppAuthActivity.class).putExtras(launch.toBundle())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            RNAppAuthActivity first = activities.awaitNewBrowser();
            if (!waitFor(() -> bindingSession(first))) throw new AssertionError("The Trusted Web Activity launch did not wait for a session");
            runOnMainSync(first::recreate);
            RNAppAuthActivity recreated = activities.awaitNewBrowser();
            // Before the fix the new instance settled user_cancelled at once and opened nothing. After the
            // intercepted start it may settle the same way, as in interceptedLaunch.
            boolean opened = waitFor(() -> intercepted.size() > before) && recorder.awaitPresented(launch.getState());
            check(activities.awaitDestroyed(first) && opened,
                    "o a Trusted Web Activity launch recreated while it waits for its session opens the browser");
            runOnMainSync(recreated::finish);
            if (!activities.awaitDestroyed(recreated)) throw new AssertionError("The recreated launch did not settle");
        } finally {
            sessionService(false);
        }
    }

    /**
     * A Trusted Web Activity sign-in whose browser step ends while it waits for the browser's Custom
     * Tabs session: the activity finishes, or cancel() runs. The flow settles, no browser opens, and
     * the next sign-in opens and resolves. The module's launch is sent on to the fake browser, whose
     * service never connects, so the wait lasts until the session times out.
     */
    private void endedWhileBinding(boolean cancel) throws Exception {
        String state = cancel ? "twa-cancelled-binding-state" : "twa-finished-binding-state";
        String held = "com.example.heldLaunch";
        List<BrowserLaunch> launches = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger browserStarts = new AtomicInteger();
        ActivityMonitor monitor = new ActivityMonitor() {
            @Override public ActivityResult onStartActivity(Intent intent) {
                if (Intent.ACTION_VIEW.equals(intent.getAction()) && FAKE_BROWSER.equals(intent.getPackage())) {
                    browserStarts.incrementAndGet();
                    return new ActivityResult(Activity.RESULT_CANCELED, null);
                }
                boolean toActivity = intent.getComponent() != null && RNAppAuthActivity.class.getName().equals(intent.getComponent().getClassName());
                BrowserLaunch launch = toActivity && !intent.hasExtra(held) ? BrowserLaunch.Companion.from(intent.getExtras()) : null;
                if (launch == null || !launch.getTrustedWebActivity()) return null;
                launches.add(launch);
                return new ActivityResult(Activity.RESULT_CANCELED, null);
            }
        };
        sessionService(true);
        addMonitor(monitor);
        RNAppAuthModule module = module();
        try {
            Result signIn = authorize(module, state, true, REDIRECT, false, true);
            if (!waitFor(() -> !launches.isEmpty())) throw new AssertionError("The Trusted Web Activity launch did not start");
            BrowserLaunch sent = launches.get(0);
            BrowserLaunch toFake = new BrowserLaunch(sent.getKind(), sent.getRequest(), sent.getState(), sent.getPath(), FAKE_BROWSER,
                    true, sent.getEphemeral(), true, null);
            activities.skipCreated();
            getTargetContext().startActivity(new Intent(getTargetContext(), RNAppAuthActivity.class).putExtras(toFake.toBundle())
                    .putExtra(held, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            RNAppAuthActivity activity = activities.awaitNewBrowser();
            if (!waitFor(() -> bindingSession(activity))) throw new AssertionError("The Trusted Web Activity launch did not wait for a session");
            AtomicBoolean endedWhileWaiting = new AtomicBoolean();
            Result cancelled = new Result();
            runOnMainSync(() -> {
                endedWhileWaiting.set(waitingForSession(activity));
                if (cancel) module.cancel(cancelled.promise); else activity.finish();
            });
            signIn.waitForSettlement();
            boolean settled = cancel
                    ? Boolean.TRUE.equals(cancelled.await()) && "flow_cancelled".equals(signIn.error)
                    : "authentication_failed".equals(signIn.error);
            check(endedWhileWaiting.get() && settled && signIn.settlements.get() == 1 && activities.awaitDestroyed(activity) &&
                            waitForQuiet(() -> browserStarts.get() == 0),
                    "o a Trusted Web Activity sign-in " + (cancel ? "cancelled" : "whose activity finishes") +
                            " while it waits for its session rejects " + signIn.error + " and opens no browser");
        } finally {
            removeMonitor(monitor);
            sessionService(false);
        }
        String next = state + "-next";
        Result after = authorize(module, next, true);
        boolean opened = waitFor(() -> opened(next));
        if (opened) redirect(next, "code-" + next);
        Object code = opened ? after.await() : null;
        check(code != null && ("code-" + next).equals(((ReadableMap) code).getString("authorizationCode")) && after.settlements.get() == 1,
                "o the next sign-in then opens and resolves");
        waitFor(this::noBrowserStep);
        activities.skipCreated();
        module.invalidate();
    }

    /**
     * A Trusted Web Activity sign-in that gets a callback with no state to its redirect URL (a late one
     * of an earlier sign-in, say) while it waits for the browser's Custom Tabs session. Its own state is
     * not out yet, so the callback is not its own: the receiver drops it, the browser opens when the
     * wait ends, and the sign-in completes with its own redirect. The next sign-in then gets the slot
     * without cancel(). The module's launch is sent on to the fake browser, whose service never
     * connects, so the wait lasts until the session times out; the fake browser then stays open.
     */
    private void callbackWhileBinding() throws Exception {
        String state = "twa-callback-binding-state";
        String held = "com.example.heldLaunch";
        List<BrowserLaunch> launches = Collections.synchronizedList(new ArrayList<>());
        ActivityMonitor monitor = new ActivityMonitor() {
            @Override public ActivityResult onStartActivity(Intent intent) {
                boolean toActivity = intent.getComponent() != null && RNAppAuthActivity.class.getName().equals(intent.getComponent().getClassName());
                BrowserLaunch launch = toActivity && !intent.hasExtra(held) ? BrowserLaunch.Companion.from(intent.getExtras()) : null;
                if (launch == null || !launch.getTrustedWebActivity()) return null;
                launches.add(launch);
                return new ActivityResult(Activity.RESULT_CANCELED, null);
            }
        };
        sessionService(true);
        addMonitor(monitor);
        RNAppAuthModule module = module();
        Result signIn = authorize(module, state, true, REDIRECT, false, true);
        RNAppAuthActivity activity;
        boolean waitedThroughCallback;
        try {
            if (!waitFor(() -> !launches.isEmpty())) throw new AssertionError("The Trusted Web Activity launch did not start");
            BrowserLaunch sent = launches.get(0);
            BrowserLaunch toFake = new BrowserLaunch(sent.getKind(), sent.getRequest(), sent.getState(), sent.getPath(), FAKE_BROWSER,
                    true, sent.getEphemeral(), true, null);
            activities.skipCreated();
            getTargetContext().startActivity(new Intent(getTargetContext(), RNAppAuthActivity.class).putExtras(toFake.toBundle())
                    .putExtra(held, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            activity = activities.awaitNewBrowser();
            if (!waitFor(() -> bindingSession(activity))) throw new AssertionError("The Trusted Web Activity launch did not wait for a session");
            int received = activities.receivers.get();
            startRedirect(Uri.parse(REDIRECT));
            if (!waitFor(() -> activities.receivers.get() > received)) throw new AssertionError("The receiver did not get the callback");
            // The session times out a second after the launch began; the callback must land inside it.
            waitedThroughCallback = bindingSession(activity) || activities.destroyed.contains(activity);
        } finally {
            removeMonitor(monitor);
        }
        try {
            if (!waitedThroughCallback) throw new AssertionError("The callback arrived after the session wait ended");
            boolean opened = waitFor(() -> opened(state));
            check(opened && signIn.settlements.get() == 0 && !activities.destroyed.contains(activity),
                    "o a callback with no state during a Trusted Web Activity's session wait is dropped, and the browser opens");
            if (opened) redirect(state, "code-" + state);
            Object code = opened ? signIn.await() : null;
            check(code != null && ("code-" + state).equals(((ReadableMap) code).getString("authorizationCode")) &&
                            signIn.settlements.get() == 1 && activities.awaitDestroyed(activity),
                    "o the sign-in then completes with its own redirect");
        } finally {
            sessionService(false);
        }
        String next = state + "-next";
        Result after = authorize(module, next, true);
        boolean nextOpened = waitFor(() -> opened(next));
        if (nextOpened) redirect(next, "code-" + next);
        after.waitForSettlement();
        check(after.error == null && ("code-" + next).equals(((ReadableMap) after.value).getString("authorizationCode")) &&
                        after.settlements.get() == 1,
                "o the next sign-in then gets the slot without cancel() and resolves");
        waitFor(this::noBrowserStep);
        activities.skipCreated();
        module.invalidate();
    }

    /** Turns the fake browser's SilentCustomTabsService on or off, through the fake browser itself. */
    private void sessionService(boolean enabled) throws InterruptedException {
        // An explicit component and no package: the browser monitors only stop intents with a package.
        getTargetContext().startActivity(new Intent(Intent.ACTION_VIEW,
                Uri.parse("http://127.0.0.1/?rnaa_fake=session-service&rnaa_enabled=" + enabled))
                .setComponent(new ComponentName(FAKE_BROWSER, "com.example.FakeBrowserActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Intent bind = new Intent(CustomTabsService.ACTION_CUSTOM_TABS_CONNECTION).setPackage(FAKE_BROWSER);
        if (!waitFor(() -> getTargetContext().getPackageManager().queryIntentServices(bind, 0).isEmpty() != enabled)) {
            throw new AssertionError("The fake browser's Custom Tabs service is not " + (enabled ? "on" : "off"));
        }
        waitFor(() -> !topResumed().contains(FAKE_BROWSER + "/com.example.FakeBrowserActivity"));
    }

    private boolean bindingSession(RNAppAuthActivity activity) {
        AtomicBoolean waiting = new AtomicBoolean();
        runOnMainSync(() -> waiting.set(waitingForSession(activity)));
        return waiting.get();
    }

    /** Main thread. */
    private static boolean waitingForSession(RNAppAuthActivity activity) {
        try {
            java.lang.reflect.Field field = RNAppAuthActivity.class.getDeclaredField("sessionBinding");
            field.setAccessible(true);
            Object binding = field.get(activity);
            return binding != null && (Boolean) binding.getClass().getMethod("getWaiting").invoke(binding);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private BrowserLaunch trustedLaunch(String state, String browser) {
        AuthorizationRequest request = request(fixtureConfiguration(9), state, "stay", null);
        return new BrowserLaunch(FlowKind.Authorize, request.jsonSerializeString(), request.state, BrowserPath.CustomTabs,
                browser, true, false, true, null);
    }

    // ---- (t): a plain Custom Tab opens on the warm-up's session, once ----

    private void warmedCustomTab(List<Intent> intercepted, Recorder recorder) throws Exception {
        RNAppAuthModule warmed = module();
        Result prefetch = new Result();
        warmed.prefetchConfiguration(JavaOnlyMap.of(
                "serviceConfiguration", JavaOnlyMap.of(
                        "authorizationEndpoint", "http://127.0.0.1:9/authorize",
                        "tokenEndpoint", "http://127.0.0.1:9/token"),
                "clientId", "fixture-client",
                "redirectUrl", REDIRECT,
                "warmAndPrefetchChrome", true,
                "androidAllowCustomBrowsers", com.facebook.react.bridge.JavaOnlyArray.of("chromeCustomTab"),
                "dangerouslyAllowInsecureHttpRequests", true), prefetch.promise);
        check(Boolean.TRUE.equals(prefetch.await()) && waitFor(this::warmSessionHeld), "t prefetchConfiguration warms up Chrome and holds its session");
        // The module took the sink; the launches below belong to no flow of it.
        sink.listen(recorder);
        Intent sent = interceptedLaunch(plainLaunch("warm-chrome-state", CHROME), intercepted, recorder);
        Intent next = interceptedLaunch(plainLaunch("unwarmed-chrome-state", CHROME), intercepted, recorder);
        check(sent.getExtras() != null && sent.getExtras().getBinder(CustomTabsIntent.EXTRA_SESSION) != null &&
                        !sent.getBooleanExtra(TrustedWebUtils.EXTRA_LAUNCH_AS_TRUSTED_WEB_ACTIVITY, false) &&
                        (next.getExtras() == null || next.getExtras().getBinder(CustomTabsIntent.EXTRA_SESSION) == null),
                "t the next Custom Tab in Chrome opens on the warm-up's session, as no TWA, and only that one");
        warmed.invalidate();
    }

    // ---- (u): a warm-up callback that finishes after its binding was released or replaced ----

    private void staleWarmupCallbacks() throws Exception {
        Class<?> warmupClass = Class.forName("com.rnappauth.browser.CustomTabsWarmup");
        Object warmup = warmupClass.getDeclaredConstructor(Context.class).newInstance(getTargetContext());
        java.lang.reflect.Method warmUp = warmupClass.getMethod("warmUp", String.class, List.class);
        java.lang.reflect.Method release = warmupClass.getMethod("release");
        java.lang.reflect.Field connection = warmupClass.getDeclaredField("connection");
        connection.setAccessible(true);
        List<String> chromeTab = Collections.singletonList("chromeCustomTab");
        String url = "http://127.0.0.1:9/authorize";

        // A client of Chrome's Custom Tabs service, to run a binding's callback by hand.
        CountDownLatch connected = new CountDownLatch(1);
        CustomTabsClient[] client = new CustomTabsClient[1];
        ComponentName[] component = new ComponentName[1];
        CustomTabsServiceConnection own = new CustomTabsServiceConnection() {
            @Override
            public void onCustomTabsServiceConnected(ComponentName name, CustomTabsClient tabsClient) {
                component[0] = name;
                client[0] = tabsClient;
                connected.countDown();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {}
        };
        check(CustomTabsClient.bindCustomTabsService(getTargetContext(), CHROME, own) && connected.await(10, TimeUnit.SECONDS),
                "u a client of Chrome's Custom Tabs service connects");
        try {
            clearWarmSession();
            runOnMainSync(() -> invoke(warmUp, warmup, url, chromeTab));
            CustomTabsServiceConnection released = (CustomTabsServiceConnection) connection.get(warmup);
            runOnMainSync(() -> invoke(release, warmup));
            clearWarmSession();
            runOnMainSync(() -> released.onCustomTabsServiceConnected(component[0], client[0]));
            check(released != null && !warmSessionHeld(), "u a callback that finishes after release() offers no session");

            runOnMainSync(() -> invoke(warmUp, warmup, url, chromeTab));
            CustomTabsServiceConnection replaced = (CustomTabsServiceConnection) connection.get(warmup);
            runOnMainSync(() -> invoke(warmUp, warmup, url, chromeTab));
            Object current = connection.get(warmup);
            boolean currentOffered = waitFor(() -> {
                try {
                    return current != null && warmSessionOwner() == current;
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError(error);
                }
            });
            runOnMainSync(() -> replaced.onCustomTabsServiceConnected(component[0], client[0]));
            check(replaced != null && currentOffered && warmSessionOwner() == current,
                    "u a callback that finishes after its binding was replaced offers no session");
        } finally {
            runOnMainSync(() -> invoke(release, warmup));
            getTargetContext().unbindService(own);
            clearWarmSession();
        }
    }

    private static void invoke(java.lang.reflect.Method method, Object target, Object... args) {
        try {
            method.invoke(target, args);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private void clearWarmSession() throws ReflectiveOperationException {
        Class<?> holder = Class.forName("com.rnappauth.browser.WarmSession");
        holder.getMethod("take", String.class).invoke(holder.getField("INSTANCE").get(null), CHROME);
    }

    private Object warmSessionOwner() throws ReflectiveOperationException {
        Class<?> holder = Class.forName("com.rnappauth.browser.WarmSession");
        java.lang.reflect.Field owner = holder.getDeclaredField("owner");
        owner.setAccessible(true);
        return owner.get(holder.getField("INSTANCE").get(null));
    }

    private boolean warmSessionHeld() {
        try {
            Class<?> holder = Class.forName("com.rnappauth.browser.WarmSession");
            java.lang.reflect.Field session = holder.getDeclaredField("session");
            session.setAccessible(true);
            return session.get(holder.getField("INSTANCE").get(null)) != null;
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private BrowserLaunch plainLaunch(String state, String browser) {
        AuthorizationRequest request = request(fixtureConfiguration(9), state, "stay", null);
        return new BrowserLaunch(FlowKind.Authorize, request.jsonSerializeString(), request.state, BrowserPath.CustomTabs,
                browser, true, false, false, null);
    }

    /** Starts [launch], returns the browser intent RNAppAuthActivity sent, and ends the launch. */
    private Intent interceptedLaunch(BrowserLaunch launch, List<Intent> intercepted, Recorder recorder) throws Exception {
        int before = intercepted.size();
        activities.skipCreated();
        getTargetContext().startActivity(new Intent(getTargetContext(), RNAppAuthActivity.class).putExtras(launch.toBundle())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        RNAppAuthActivity activity = activities.awaitNewBrowser();
        if (!waitFor(() -> intercepted.size() > before) || !recorder.awaitPresented(launch.getState())) {
            throw new AssertionError("RNAppAuthActivity did not open the browser for " + launch.getState());
        }
        // No browser opened, so the instance may already have settled the launch as a closed browser.
        // A redirect would then start a second instance; finishing ends the launch either way.
        runOnMainSync(activity::finish);
        if (!activities.awaitDestroyed(activity)) throw new AssertionError("The intercepted launch did not settle");
        return intercepted.get(before);
    }

    // ---- (p): AppAuth's own activity stays for other AppAuth clients in the app ----

    private void appAuthManagementActivity() throws Exception {
        PackageManager packages = getTargetContext().getPackageManager();
        boolean declared;
        try {
            packages.getActivityInfo(new ComponentName(getTargetContext(), MANAGEMENT), 0);
            declared = true;
        } catch (PackageManager.NameNotFoundException error) {
            declared = false;
        }
        AuthorizationRequest request = request(fixtureConfiguration(9), "management-state", null, null);
        Intent start = AuthorizationManagementActivity.createStartForResultIntent(getTargetContext(), request,
                new Intent(Intent.ACTION_VIEW, request.toUri()));
        check(declared && packages.resolveActivity(start, 0) != null,
                "p the merged manifest keeps " + MANAGEMENT + ", so another AppAuth client's intent resolves");
    }

    /**
     * A live RNAppAuthActivity has taken the launch whose request carries [state] and its browser
     * shows: the activity stopped after it last resumed, which is where it opens the browser.
     */
    private boolean opened(String state) {
        try {
            java.lang.reflect.Field launch = RNAppAuthActivity.class.getDeclaredField("launch");
            java.lang.reflect.Field started = RNAppAuthActivity.class.getDeclaredField("started");
            launch.setAccessible(true);
            started.setAccessible(true);
            synchronized (activities.created) {
                for (RNAppAuthActivity activity : activities.created) {
                    if (activities.destroyed.contains(activity)) continue;
                    BrowserLaunch current = (BrowserLaunch) launch.get(activity);
                    if (current != null && state.equals(current.getState()) && started.getBoolean(activity) &&
                            activities.coveredSinceResumed(activity)) return true;
                }
            }
            return false;
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    // ---- (s): claims and claims_locales go to the authorization request ----

    private void claimsReachTheBrowser() throws Exception {
        clearStash();
        RNAppAuthModule module = module();
        String state = "claims-state";
        String claims = "{\"id_token\":{\"acr\":{\"essential\":true}}}";
        Result signIn = authorize(module, state, true, REDIRECT, false, false,
                JavaOnlyMap.of("state", state, "claims", claims, "claims_locales", "en fr"));
        if (!waitFor(() -> opened(state))) {
            signIn.waitForSettlement();
            throw new AssertionError("The browser did not open: " + signIn.error + ": " + signIn.message);
        }
        Uri sent = launchFor(state).browserUri();
        redirect(state, "claims-code");
        check("claims-code".equals(((ReadableMap) signIn.await()).getString("authorizationCode")) &&
                        new org.json.JSONObject(claims).toString().equals(new org.json.JSONObject(sent.getQueryParameter("claims")).toString()) &&
                        "en fr".equals(sent.getQueryParameter("claims_locales")),
                "s claims and claims_locales in additionalParameters reach the authorization request");
        waitFor(this::noBrowserStep);
        activities.skipCreated();
        module.invalidate();
    }

    private BrowserLaunch launchFor(String state) {
        try {
            java.lang.reflect.Field launch = RNAppAuthActivity.class.getDeclaredField("launch");
            launch.setAccessible(true);
            synchronized (activities.created) {
                for (RNAppAuthActivity activity : activities.created) {
                    BrowserLaunch current = (BrowserLaunch) launch.get(activity);
                    if (current != null && state.equals(current.getState())) return current;
                }
            }
            throw new AssertionError("No launch for " + state);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private boolean noBrowserStep() {
        synchronized (activities.created) {
            for (RNAppAuthActivity activity : activities.created) if (!activities.destroyed.contains(activity)) return false;
        }
        return true;
    }

    private static boolean redirectFor(Delivery delivery, String state) {
        RedirectOutcome outcome = delivery.getOutcome();
        return state.equals(delivery.getLaunchState()) && outcome instanceof RedirectOutcome.Redirect &&
                ((RedirectOutcome.Redirect) outcome).getStateMatches() && state.equals(((RedirectOutcome.Redirect) outcome).getState());
    }

    private static boolean redirectFor(List<Delivery> deliveries, String state) {
        synchronized (deliveries) {
            return deliveries.stream().filter(delivery -> state.equals(delivery.getLaunchState())).count() == 1 &&
                    deliveries.stream().anyMatch(delivery -> redirectFor(delivery, state));
        }
    }

    private static boolean cancelledFor(List<Delivery> deliveries, String state) {
        synchronized (deliveries) {
            return deliveries.stream().filter(delivery -> state.equals(delivery.getLaunchState())).count() == 1 &&
                    deliveries.stream().anyMatch(delivery -> state.equals(delivery.getLaunchState()) &&
                            delivery.getOutcome() instanceof RedirectOutcome.UserCancelled && !delivery.getRecoverable());
        }
    }

    /** Closes a fake browser left open (rnaa_fake=stay) once its RNAppAuthActivity is gone. */
    private void closeFakeBrowser() throws Exception {
        if (awaitFakeBrowserInFront()) shell("input keyevent KEYCODE_BACK");
        waitFor(() -> !topResumed().contains(FAKE_BROWSER + "/com.example.FakeBrowserActivity"));
    }

    // ---- (h): process-death recovery, through the sink ----

    private void recovery() throws Exception {
        clearStash();
        check(resume(module(), false, null, "basic", null, null).await() == null, "1 empty startup");

        seed(redirect(fixtureConfiguration(1), true, null));
        ReadableMap code = (ReadableMap) resume(module(), true, null, "basic", null, null).await();
        check("fixture-code".equals(code.getString("authorizationCode")) && VERIFIER.equals(code.getString("codeVerifier")) &&
                code.hasKey("state") && !code.hasKey("accessTokenExpirationTime"), "2 skip exchange preserves PKCE (10.0 keys)");
        check(resume(module(), true, null, "basic", null, null).await() == null, "3 claim only once");

        seed(redirect(fixtureConfiguration(1), false, null));
        code = (ReadableMap) resume(module(), true, null, "basic", null, null).await();
        check(!code.hasKey("codeVerifier"), "4 skip exchange without PKCE");

        seed(new Delivery(new Object(), "cancelled-state", FlowKind.Authorize, new RedirectOutcome.UserCancelled("The browser was closed"), false));
        check(!stash.getHasPending() && resume(module(), false, null, "basic", null, null).await() == null,
                "5 a cancel is never kept for recovery");

        clearStash();
        RNAppAuthModule orphaned = module();
        sink.deliver(redirect(fixtureConfiguration(1), true, null));
        check(resume(orphaned, true, null, "basic", null, null).await() != null, "6 the live module leaves an orphaned result for recovery");

        clearStash();
        RNAppAuthModule earlyRecovery = module();
        Delivery early = redirect(fixtureConfiguration(1), true, null);
        sink.deliver(early);
        if (resume(earlyRecovery, true, null, "basic", null, null).await() == null) {
            throw new AssertionError("Early recovery did not claim its result");
        }
        sink.deliver(early);
        check(resume(earlyRecovery, true, null, "basic", null, null).await() == null,
                "9 a repeated delivery cannot restash a recovered result");

        seed(redirect(fixtureConfiguration(1), true, null));
        RNAppAuthModule.stashAuthorizationResult(null);
        RNAppAuthModule.stashAuthorizationResult(new Intent().setData(Uri.parse(REDIRECT + "?code=shim-code&state=s")));
        ReadableMap afterShim = (ReadableMap) resume(module(), true, null, "basic", null, null).await();
        check("fixture-code".equals(afterShim.getString("authorizationCode")) && resume(module(), true, null, "basic", null, null).await() == null,
                "h the deprecated stashAuthorizationResult neither clears nor stashes");

        try (TokenEndpoint endpoint = new TokenEndpoint(false)) {
            seed(redirect(fixtureConfiguration(endpoint.port()), true, null));
            ReadableMap tokens = (ReadableMap) resume(module(), false, "fixture-secret", "basic", null,
                    JavaOnlyMap.of("token", JavaOnlyMap.of("X-Fixture", "custom"))).await();
            check("fixture-access-token".equals(tokens.getString("accessToken")) &&
                    !tokens.hasKey("idToken") && !tokens.hasKey("refreshToken") &&
                    endpoint.request().contains("authorization: Basic ") &&
                    endpoint.request().contains("x-fixture: custom") &&
                    endpoint.request().contains("code_verifier=" + VERIFIER), "14 basic auth, token headers and original verifier");
        }

        try (TokenEndpoint endpoint = new TokenEndpoint(false)) {
            seed(redirect(fixtureConfiguration(endpoint.port()), true, null));
            resume(module(), false, "fixture-secret", "post", null, null).await();
            check(endpoint.request().contains("client_secret=fixture-secret") &&
                    !endpoint.request().contains("authorization: Basic "), "15 post client authentication");
        }

        try (TokenEndpoint endpoint = new TokenEndpoint(false)) {
            seed(redirect(fixtureConfiguration(endpoint.port()), true, null));
            RNAppAuthModule recovered = module();
            Result first = resume(recovered, false, null, "basic",
                    JavaOnlyMap.of("audience", "fixture-api", "prompt", "login", "nonce", "original-nonce", "state", "original-state"), null);
            Result second = resume(recovered, false, null, "basic", null, null);
            first.await();
            check(second.await() == null && endpoint.requests.get() == 1 &&
                    endpoint.request().contains("audience=fixture-api") &&
                    !endpoint.request().contains("prompt=") && !endpoint.request().contains("nonce=") &&
                    !endpoint.request().contains("state="), "16 concurrent claim and authorization-only parameters");
        }

        try (TokenEndpoint endpoint = new TokenEndpoint(true)) {
            seed(redirect(fixtureConfiguration(endpoint.port()), true, null));
            RNAppAuthModule recovered = module();
            Result failed = resume(recovered, false, null, "basic", null, null);
            failed.waitForSettlement();
            check("invalid_grant".equals(failed.error) &&
                    resume(recovered, false, null, "basic", null, null).await() == null, "17 failed exchange does not replay a consumed code");
        }

        // AppAuth checks the ID token of a real token response against the authorization request's nonce.
        try (TokenEndpoint endpoint = new TokenEndpoint(false, idToken("fixture-nonce"))) {
            seed(redirect(fixtureConfiguration(endpoint.port()), true, null, "fixture-nonce"));
            ReadableMap tokens = (ReadableMap) resume(module(), false, null, "basic", null, null).await();
            check(tokens.getString("idToken") != null, "18 an ID token with the request's nonce is accepted");
        }

        try (TokenEndpoint endpoint = new TokenEndpoint(false, idToken("other-nonce"))) {
            seed(redirect(fixtureConfiguration(endpoint.port()), true, null, "fixture-nonce"));
            Result wrongNonce = resume(module(), false, null, "basic", null, null);
            wrongNonce.waitForSettlement();
            check("token_exchange_failed".equals(wrongNonce.error) && endpoint.requests.get() == 1,
                    "19 an ID token with another nonce rejects token_exchange_failed");
        }

        // AppAuth fails a reply without token_type and throws on an empty one; the library reads both as Bearer.
        try (TokenEndpoint endpoint = new TokenEndpoint("{\"access_token\":\"fixture-access-token\",\"expires_in\":\"3600\"}")) {
            seed(redirect(fixtureConfiguration(endpoint.port()), true, null));
            ReadableMap tokens = (ReadableMap) resume(module(), false, null, "basic", null, null).await();
            check("Bearer".equals(tokens.getString("tokenType")) && tokens.getString("accessTokenExpirationDate") != null &&
                    !tokens.getMap("tokenAdditionalParameters").hasKey("expires_in"),
                    "20 a reply without token_type and with a string expires_in reads as Bearer with a date");
        }

        try (TokenEndpoint endpoint = new TokenEndpoint("{\"access_token\":\"fixture-access-token\",\"token_type\":\"\",\"expires_in\":\"soon\"}")) {
            seed(redirect(fixtureConfiguration(endpoint.port()), true, null));
            ReadableMap tokens = (ReadableMap) resume(module(), false, null, "basic", null, null).await();
            check("Bearer".equals(tokens.getString("tokenType")) && !tokens.hasKey("accessTokenExpirationDate"),
                    "21 a reply with an empty token_type and a non-numeric expires_in reads as Bearer without a date");
        }

        malformedTokenRepliesRecoveredAndRefresh();
        malformedRegistrationReply();

        seed(redirect(issRequiredConfiguration(), true, ""));
        Result missingIss = resume(module(), true, null, "basic", null, null);
        missingIss.waitForSettlement();
        check("authentication_error".equals(missingIss.error), "iss required by discovery and missing is rejected");

        seed(redirect(issRequiredConfiguration(), true, "https://attacker.example"));
        Result wrongIss = resume(module(), true, null, "basic", null, null);
        wrongIss.waitForSettlement();
        check("authentication_error".equals(wrongIss.error), "iss from another issuer is rejected");

        seed(redirect(issRequiredConfiguration(), true, ISSUER));
        check(resume(module(), true, null, "basic", null, null).await() != null, "iss from the discovered issuer is accepted");
    }

    // ---- requests, redirects and modules ----

    private AuthorizationServiceConfiguration fixtureConfiguration(int port) {
        return new AuthorizationServiceConfiguration(
                Uri.parse("http://127.0.0.1:" + port + "/authorize"),
                Uri.parse("http://127.0.0.1:" + port + "/token"));
    }

    private AuthorizationRequest request(AuthorizationServiceConfiguration configuration, String state, String fake, Integer resultCode) {
        return request(configuration, state, fake, resultCode, null);
    }

    /** [resultPath]: the path of the redirect the fake browser returns, in place of the redirect URL's. */
    private AuthorizationRequest request(AuthorizationServiceConfiguration configuration, String state, String fake, Integer resultCode,
                                         String resultPath) {
        return request(configuration, state, fake, resultCode, resultPath, REDIRECT);
    }

    private AuthorizationRequest request(AuthorizationServiceConfiguration configuration, String state, String fake, Integer resultCode,
                                         String resultPath, String redirectUrl) {
        Map<String, String> parameters = new HashMap<>();
        if (fake != null) parameters.put("rnaa_fake", fake);
        if (resultCode != null) parameters.put("rnaa_code", String.valueOf(resultCode));
        if (resultPath != null) parameters.put("rnaa_path", resultPath);
        return new AuthorizationRequest.Builder(configuration, "fixture-client", ResponseTypeValues.CODE, Uri.parse(redirectUrl))
                .setCodeVerifier(VERIFIER).setScope("profile").setState(state).setAdditionalParameters(parameters).build();
    }

    /**
     * A redirect parsed as RNAppAuthActivity parses it, settled as it settles. [iss]: null leaves the
     * parameter out of a provider that did not advertise it; "" leaves it out of one that requires it.
     */
    private Delivery redirect(AuthorizationServiceConfiguration configuration, boolean pkce, String iss) {
        return redirect(configuration, pkce, iss, null);
    }

    /** [nonce]: null keeps the random nonce AppAuth's builder sets. */
    private Delivery redirect(AuthorizationServiceConfiguration configuration, boolean pkce, String iss, String nonce) {
        AuthorizationRequest.Builder builder = new AuthorizationRequest.Builder(configuration, "fixture-client",
                ResponseTypeValues.CODE, Uri.parse(REDIRECT))
                .setCodeVerifier(pkce ? VERIFIER : null).setScope("profile");
        if (nonce != null) builder.setNonce(nonce);
        AuthorizationRequest request = builder.build();
        Uri.Builder uri = Uri.parse(REDIRECT).buildUpon().appendQueryParameter("code", "fixture-code").appendQueryParameter("state", request.state);
        if (iss != null && !iss.isEmpty()) uri.appendQueryParameter("iss", iss);
        RedirectOutcome outcome = RedirectParsing.INSTANCE.authorization(request, uri.build());
        return new Delivery(new Object(), request.getState(), FlowKind.Authorize, outcome, true);
    }

    /**
     * An unsigned ID token for fixture-client. AppAuth does not check signatures, and without a
     * discovery document it does not check the issuer either, so only aud, exp, iat and nonce count.
     */
    private static String idToken(String nonce) throws Exception {
        long now = System.currentTimeMillis() / 1000;
        JSONObject claims = new JSONObject().put("iss", ISSUER).put("sub", "fixture-user").put("aud", "fixture-client")
                .put("exp", now + 3600).put("iat", now).put("nonce", nonce);
        int flags = android.util.Base64.URL_SAFE | android.util.Base64.NO_PADDING | android.util.Base64.NO_WRAP;
        return android.util.Base64.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8), flags) + "." +
                android.util.Base64.encodeToString(claims.toString().getBytes(StandardCharsets.UTF_8), flags) + ".c2lnbmF0dXJl";
    }

    /** A configuration whose discovery document requires the RFC 9207 iss parameter. */
    private AuthorizationServiceConfiguration issRequiredConfiguration() throws Exception {
        JSONObject document = new JSONObject()
                .put("issuer", ISSUER)
                .put("authorization_endpoint", ISSUER + "/authorize")
                .put("token_endpoint", ISSUER + "/token")
                .put("jwks_uri", ISSUER + "/jwks")
                .put("response_types_supported", new org.json.JSONArray().put("code"))
                .put("subject_types_supported", new org.json.JSONArray().put("public"))
                .put("id_token_signing_alg_values_supported", new org.json.JSONArray().put("RS256"))
                .put("authorization_response_iss_parameter_supported", true);
        return new AuthorizationServiceConfiguration(new AuthorizationServiceDiscovery(document));
    }

    /** A module, as each React instance creates one: it listens on the sink until invalidate(). */
    private RNAppAuthModule module() {
        BridgeReactContext context = new BridgeReactContext(getTargetContext());
        if (host != null) {
            Activity current = host;
            runOnMainSync(() -> context.onHostResume(current));
        }
        RNAppAuthModule module = new RNAppAuthModule(context);
        contexts.put(module, context);
        return module;
    }

    private Result resume(RNAppAuthModule module, boolean skip, String secret, String method, ReadableMap parameters, ReadableMap headers) {
        JavaOnlyMap request = JavaOnlyMap.of(
                "connectionTimeoutSeconds", 5,
                "dangerouslyAllowInsecureHttpRequests", true,
                "clientAuthMethod", method,
                "skipCodeExchange", skip);
        if (secret != null) request.putString("clientSecret", secret);
        if (parameters != null) request.putMap("additionalParameters", parameters);
        if (headers != null) request.putMap("customHeaders", headers);
        Result result = new Result();
        module.resumePendingAuthorize(request, result.promise);
        return result;
    }

    /** The app's activities a browser's VIEW intent for the redirect would reach. */
    private List<String> receivers() {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(REDIRECT)).addCategory(Intent.CATEGORY_BROWSABLE)
                .setPackage(getTargetContext().getPackageName());
        List<String> names = new ArrayList<>();
        for (ResolveInfo info : getTargetContext().getPackageManager().queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)) {
            names.add(info.activityInfo.name);
        }
        Collections.sort(names);
        return names;
    }

    /**
     * A result from an earlier process: delivered with no module listening, so it waits in the
     * stash. (A module that ran a flow treats a result for no live flow as late and consumes it.)
     */
    private void seed(Delivery delivery) {
        clearStash();
        sink.deliver(delivery);
    }

    /** No module listening and nothing stashed: the start of a check. */
    private void clearStash() {
        synchronized (contexts) {
            for (RNAppAuthModule module : contexts.keySet()) module.invalidate();
        }
        stash.clear();
    }

    private void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        passed++;
        status("PASS: " + name);
    }

    private void skip(String name) {
        skipped++;
        status("SKIP: " + name);
    }

    private void status(String line) {
        Bundle progress = new Bundle();
        progress.putString("stream", line + "\n");
        sendStatus(0, progress);
    }

    private static boolean waitFor(BooleanSupplier condition) throws InterruptedException {
        long deadline = SystemClock.elapsedRealtime() + 30_000;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition.getAsBoolean()) return true;
            Thread.sleep(50);
        }
        return condition.getAsBoolean();
    }

    /** The condition holds now and still holds a second later (nothing more arrived). */
    private static boolean waitForQuiet(BooleanSupplier condition) throws InterruptedException {
        if (!waitFor(condition)) return false;
        Thread.sleep(1000);
        return condition.getAsBoolean();
    }

    // ---- fixtures ----

    /** Stands in for the live module on the sink: records what RNAppAuthActivity reports. */
    private static class Recorder implements BrowserResultSink.Listener {
        final List<String> presented = Collections.synchronizedList(new ArrayList<>());
        final Map<String, BrowserPath> paths = Collections.synchronizedMap(new HashMap<>());
        final List<String> failed = Collections.synchronizedList(new ArrayList<>());
        final List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());

        @Override public boolean shouldOpen(String state) { return true; }
        @Override public AwaitedRedirect awaitedRedirect() { return null; }
        @Override public void presented(String state, BrowserPath path) { paths.put(state, path); presented.add(state); }
        @Override public void presentFailed(String state, LaunchFailure failure) { if (failure instanceof LaunchFailure.StartFailed) failed.add(state); }
        @Override public Function0<Unit> accept(Delivery delivery) { deliveries.add(delivery); return () -> Unit.INSTANCE; }

        boolean awaitPresented(String state) throws InterruptedException { return waitFor(() -> presented.contains(state)); }

        Delivery awaitDelivery() throws InterruptedException {
            if (!waitFor(() -> !deliveries.isEmpty())) throw new AssertionError("No delivery");
            return deliveries.get(0);
        }
    }

    /** RNAppAuthActivity instances of this process and the host's resumes, from the lifecycle callbacks. */
    private class ActivityLog implements Application.ActivityLifecycleCallbacks {
        final List<RNAppAuthActivity> created = Collections.synchronizedList(new ArrayList<>());
        final List<RNAppAuthActivity> restored = Collections.synchronizedList(new ArrayList<>());
        final List<Activity> stopped = Collections.synchronizedList(new ArrayList<>());
        final List<Activity> destroyed = Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger hostResumes = new AtomicInteger();
        /** RNAppAuthRedirectActivity instances that have finished their onCreate. */
        final AtomicInteger receivers = new AtomicInteger();
        private final AtomicInteger clock = new AtomicInteger();
        private final Map<Activity, Integer> lastResumed = Collections.synchronizedMap(new HashMap<>());
        private final Map<Activity, Integer> lastStopped = Collections.synchronizedMap(new HashMap<>());
        /** Finishes the next RNAppAuthActivity at the end of its onCreate, before it can open the browser. */
        volatile boolean finishNextOnCreate;
        private int seen;

        int seen() { return seen; }

        /** Instances created so far are not new browsers for awaitNewBrowser(). */
        void skipCreated() { seen = created.size(); }

        RNAppAuthActivity awaitNewBrowser() throws InterruptedException {
            if (!waitFor(() -> created.size() > seen)) throw new AssertionError("RNAppAuthActivity did not start");
            return created.get(seen++);
        }

        boolean awaitDestroyed(Activity activity) throws InterruptedException { return waitFor(() -> destroyed.contains(activity)); }

        boolean coveredSinceResumed(Activity activity) {
            Integer resumed = lastResumed.get(activity);
            Integer stopped = lastStopped.get(activity);
            return resumed != null && stopped != null && stopped > resumed;
        }

        @Override public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            if (activity instanceof RNAppAuthActivity) {
                created.add((RNAppAuthActivity) activity);
                if (savedInstanceState != null) restored.add((RNAppAuthActivity) activity);
            }
            // onActivityPostCreated is called from API 29 on.
            if (Build.VERSION.SDK_INT < 29) onActivityPostCreated(activity, savedInstanceState);
        }
        @Override public void onActivityPostCreated(Activity activity, Bundle savedInstanceState) {
            if (activity.getClass().getName().equals(RECEIVER)) receivers.incrementAndGet();
            if (activity instanceof RNAppAuthActivity && finishNextOnCreate) {
                finishNextOnCreate = false;
                activity.finish();
            }
        }
        @Override public void onActivityResumed(Activity activity) {
            lastResumed.put(activity, clock.incrementAndGet());
            if (activity == host) hostResumes.incrementAndGet();
        }
        @Override public void onActivityStopped(Activity activity) {
            lastStopped.put(activity, clock.incrementAndGet());
            stopped.add(activity);
        }
        @Override public void onActivityDestroyed(Activity activity) { destroyed.add(activity); }
        @Override public void onActivityStarted(Activity activity) { }
        @Override public void onActivityPaused(Activity activity) { }
        @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) { }
    }

    private static class Result {
        final CountDownLatch settled = new CountDownLatch(1);
        final AtomicInteger settlements = new AtomicInteger();
        volatile Object value;
        volatile String error;
        volatile String message = "";
        final Promise promise = (Promise) Proxy.newProxyInstance(Promise.class.getClassLoader(), new Class<?>[]{Promise.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("resolve") || method.getName().equals("reject")) {
                        if (method.getName().equals("resolve")) {
                            value = arguments[0];
                        } else {
                            error = String.valueOf(arguments[0]);
                            if (arguments.length > 1 && arguments[1] instanceof String) message = (String) arguments[1];
                        }
                        settlements.incrementAndGet();
                        settled.countDown();
                    }
                    return null;
                });
        void waitForSettlement() throws InterruptedException {
            if (!settled.await(30, TimeUnit.SECONDS)) throw new AssertionError("Promise timed out");
        }
        Object await() throws InterruptedException {
            waitForSettlement();
            if (error != null) throw new AssertionError(error + ": " + message);
            return value;
        }
    }

    private static class TokenEndpoint implements AutoCloseable {
        final ServerSocket server = new ServerSocket(0);
        final AtomicInteger requests = new AtomicInteger();
        volatile String captured;
        volatile Throwable failure;
        TokenEndpoint(boolean fail) throws Exception {
            this(fail, null);
        }
        TokenEndpoint(boolean fail, String idToken) throws Exception {
            this(fail, idToken, null);
        }
        TokenEndpoint(String reply) throws Exception {
            this(false, null, reply);
        }
        TokenEndpoint(int status, String reply) throws Exception {
            this(status, false, null, reply);
        }
        TokenEndpoint(boolean fail, String idToken, String reply) throws Exception {
            this(fail ? 400 : 200, fail, idToken, reply);
        }
        private TokenEndpoint(int status, boolean fail, String idToken, String reply) throws Exception {
            Thread worker = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    socket.setSoTimeout(10000);
                    BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                    StringBuilder request = new StringBuilder();
                    int length = 0;
                    String line;
                    while ((line = reader.readLine()) != null && !line.isEmpty()) {
                        String normalized = line.toLowerCase(Locale.ROOT);
                        request.append(normalized.startsWith("authorization:") ? "authorization:" + line.substring(line.indexOf(':') + 1) : normalized).append('\n');
                        if (normalized.startsWith("content-length:")) length = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
                    }
                    char[] body = new char[length];
                    int offset = 0;
                    while (offset < length) {
                        int count = reader.read(body, offset, length - offset);
                        if (count < 0) throw new AssertionError("Incomplete HTTP body");
                        offset += count;
                    }
                    captured = request.append(body).toString();
                    requests.incrementAndGet();
                    String response = reply != null ? reply : fail ? "{\"error\":\"invalid_grant\"}" :
                            "{\"access_token\":\"fixture-access-token\",\"token_type\":\"Bearer\",\"expires_in\":3600" +
                                    (idToken == null ? "" : ",\"id_token\":\"" + idToken + "\"") + "}";
                    byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                    socket.getOutputStream().write(("HTTP/1.1 " + status + (status < 300 ? " OK" : " Error") +
                            "\r\nContent-Type: application/json\r\nContent-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    socket.getOutputStream().write(bytes);
                    socket.getOutputStream().flush();
                } catch (Throwable error) { failure = error; }
            }, "RNAppAuth-token-fixture");
            worker.setDaemon(true);
            worker.start();
        }
        int port() { return server.getLocalPort(); }
        String request() {
            if (failure != null) throw new AssertionError(failure);
            if (captured == null) throw new AssertionError("No token request received");
            return captured;
        }
        public void close() throws Exception { server.close(); }
    }
}
