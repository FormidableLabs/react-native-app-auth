package com.example;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.browser.customtabs.CustomTabsClient;

import com.facebook.react.bridge.BridgeReactContext;
import com.facebook.react.bridge.JavaOnlyMap;
import com.facebook.react.bridge.Promise;
import com.facebook.react.bridge.ReadableMap;
import com.rnappauth.RNAppAuthModule;

import net.openid.appauth.AuthorizationException;
import net.openid.appauth.AuthorizationRequest;
import net.openid.appauth.AuthorizationResponse;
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
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Process-death recovery on a device: real AppAuth result Intents, the host's
 * RNAppAuthModule.stashAuthorizationResult shim, the module's activity-result listener, and real
 * token requests to a loopback endpoint. The live-flow and race checks of 9.x run as JVM tests
 * (RecoveryTest in the library) against the same coordinator.
 */
public class RNAppAuthRecoveryInstrumentation extends Instrumentation {
    private static final String VERIFIER = "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG";
    private static final String ISSUER = "https://issuer.fixture.example";
    private int passed;
    private Activity activity;
    // Each module gets its own context, as each React instance does, so listeners do not pile up.
    private final java.util.Map<RNAppAuthModule, BridgeReactContext> contexts = new java.util.IdentityHashMap<>();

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
            // The listener only needs a non-null activity argument; nothing reads it.
            runOnMainSync(() -> activity = new Activity());
            runTests();
            result.putString("stream", "\nAll " + passed + " Android recovery cases passed.\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("stream", "\nFAIL: " + android.util.Log.getStackTraceString(error) + "\n");
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private RNAppAuthModule module() {
        BridgeReactContext context = new BridgeReactContext(getTargetContext());
        RNAppAuthModule module = new RNAppAuthModule(context);
        contexts.put(module, context);
        return module;
    }

    private Intent response(int port, boolean pkce) {
        return response(new AuthorizationServiceConfiguration(
                Uri.parse("http://127.0.0.1:" + port + "/authorize"),
                Uri.parse("http://127.0.0.1:" + port + "/token")), pkce, null);
    }

    private Intent response(AuthorizationServiceConfiguration configuration, boolean pkce, String iss) {
        AuthorizationRequest request = new AuthorizationRequest.Builder(configuration, "fixture-client",
                ResponseTypeValues.CODE, Uri.parse("io.identityserver.demo:/oauthredirect"))
                .setCodeVerifier(pkce ? VERIFIER : null).setScope("profile").build();
        AuthorizationResponse.Builder builder = new AuthorizationResponse.Builder(request)
                .setAuthorizationCode("fixture-code").setState(request.state);
        if (iss != null) {
            builder.setAdditionalParameters(java.util.Collections.singletonMap("iss", iss));
        }
        return builder.build().toIntent();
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

    /** What React Native does with an activity result: dispatch it to the module's listener. */
    private void dispatch(RNAppAuthModule module, int requestCode, Intent data) {
        BridgeReactContext context = contexts.get(module);
        runOnMainSync(() -> context.onActivityResult(activity, requestCode, Activity.RESULT_OK, data));
    }

    private void runTests() throws Exception {
        // The Auth Tab scenarios need a Chrome with Auth Tab (137 or later) on the emulator.
        check(CustomTabsClient.isAuthTabSupported(getTargetContext(), "com.android.chrome"),
                "f Chrome supports Auth Tab");

        RNAppAuthModule.stashAuthorizationResult(null);
        check(resume(module(), false, null, "basic", null, null).await() == null, "1 empty startup");

        RNAppAuthModule.stashAuthorizationResult(response(1, true));
        ReadableMap code = (ReadableMap) resume(module(), true, null, "basic", null, null).await();
        check("fixture-code".equals(code.getString("authorizationCode")) && VERIFIER.equals(code.getString("codeVerifier")) &&
                code.hasKey("state") && !code.hasKey("accessTokenExpirationTime"), "2 skip exchange preserves PKCE (10.0 keys)");
        check(resume(module(), true, null, "basic", null, null).await() == null, "3 claim only once");

        RNAppAuthModule.stashAuthorizationResult(response(1, false));
        code = (ReadableMap) resume(module(), true, null, "basic", null, null).await();
        check(!code.hasKey("codeVerifier"), "4 skip exchange without PKCE");

        RNAppAuthModule.stashAuthorizationResult(AuthorizationException.fromTemplate(
                AuthorizationException.GeneralErrors.USER_CANCELED_AUTH_FLOW, null).toIntent());
        Result cancelled = resume(module(), false, null, "basic", null, null);
        cancelled.waitForSettlement();
        check("user_cancelled".equals(cancelled.error) && cancelled.settlements.get() == 1, "5 cancellation rejects once with user_cancelled");

        RNAppAuthModule.stashAuthorizationResult(null);
        RNAppAuthModule orphaned = module();
        dispatch(orphaned, RNAppAuthModule.AUTHORIZATION_REQUEST_CODE, response(1, true));
        check(resume(orphaned, true, null, "basic", null, null).await() != null, "6 listener stashes orphaned response");

        RNAppAuthModule earlyRecovery = module();
        Intent earlyResponse = response(1, true);
        RNAppAuthModule.stashAuthorizationResult(earlyResponse);
        if (resume(earlyRecovery, true, null, "basic", null, null).await() == null) {
            throw new AssertionError("Early recovery did not claim its result");
        }
        dispatch(earlyRecovery, RNAppAuthModule.AUTHORIZATION_REQUEST_CODE, earlyResponse);
        RNAppAuthModule.stashAuthorizationResult(earlyResponse);
        check(resume(earlyRecovery, true, null, "basic", null, null).await() == null,
                "9 delayed activity callback cannot restash a recovered result");

        RNAppAuthModule.stashAuthorizationResult(null);
        RNAppAuthModule invalidated = module();
        invalidated.invalidate();
        dispatch(invalidated, RNAppAuthModule.AUTHORIZATION_REQUEST_CODE, response(1, true));
        check(resume(module(), true, null, "basic", null, null).await() == null, "invalidate removes the activity listener");

        try (TokenEndpoint endpoint = new TokenEndpoint(false)) {
            RNAppAuthModule.stashAuthorizationResult(response(endpoint.port(), true));
            ReadableMap tokens = (ReadableMap) resume(module(), false, "fixture-secret", "basic", null,
                    JavaOnlyMap.of("token", JavaOnlyMap.of("X-Fixture", "custom"))).await();
            check("fixture-access-token".equals(tokens.getString("accessToken")) &&
                    !tokens.hasKey("idToken") && !tokens.hasKey("refreshToken") &&
                    endpoint.request().contains("authorization: Basic ") &&
                    endpoint.request().contains("x-fixture: custom") &&
                    endpoint.request().contains("code_verifier=" + VERIFIER), "14 basic auth, token headers and original verifier");
        }

        try (TokenEndpoint endpoint = new TokenEndpoint(false)) {
            RNAppAuthModule.stashAuthorizationResult(response(endpoint.port(), true));
            resume(module(), false, "fixture-secret", "post", null, null).await();
            check(endpoint.request().contains("client_secret=fixture-secret") &&
                    !endpoint.request().contains("authorization: Basic "), "15 post client authentication");
        }

        try (TokenEndpoint endpoint = new TokenEndpoint(false)) {
            RNAppAuthModule.stashAuthorizationResult(response(endpoint.port(), true));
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
            RNAppAuthModule.stashAuthorizationResult(response(endpoint.port(), true));
            RNAppAuthModule recovered = module();
            Result failed = resume(recovered, false, null, "basic", null, null);
            failed.waitForSettlement();
            check("invalid_grant".equals(failed.error) &&
                    resume(recovered, false, null, "basic", null, null).await() == null, "17 failed exchange does not replay a consumed code");
        }

        RNAppAuthModule.stashAuthorizationResult(response(issRequiredConfiguration(), true, null));
        Result missingIss = resume(module(), true, null, "basic", null, null);
        missingIss.waitForSettlement();
        check("authentication_error".equals(missingIss.error), "iss required by discovery and missing is rejected");

        RNAppAuthModule.stashAuthorizationResult(response(issRequiredConfiguration(), true, "https://attacker.example"));
        Result wrongIss = resume(module(), true, null, "basic", null, null);
        wrongIss.waitForSettlement();
        check("authentication_error".equals(wrongIss.error), "iss from another issuer is rejected");

        RNAppAuthModule.stashAuthorizationResult(response(issRequiredConfiguration(), true, ISSUER));
        check(resume(module(), true, null, "basic", null, null).await() != null, "iss from the discovered issuer is accepted");
    }

    private void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        passed++;
        Bundle progress = new Bundle();
        progress.putString("stream", "PASS: " + name + "\n");
        sendStatus(0, progress);
    }

    private static class Result {
        final CountDownLatch settled = new CountDownLatch(1);
        final AtomicInteger settlements = new AtomicInteger();
        volatile Object value;
        volatile String error;
        final Promise promise = (Promise) Proxy.newProxyInstance(Promise.class.getClassLoader(), new Class<?>[]{Promise.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("resolve") || method.getName().equals("reject")) {
                        if (method.getName().equals("resolve")) value = arguments[0];
                        else error = String.valueOf(arguments[0]);
                        settlements.incrementAndGet();
                        settled.countDown();
                    }
                    return null;
                });
        void waitForSettlement() throws InterruptedException {
            if (!settled.await(10, TimeUnit.SECONDS)) throw new AssertionError("Promise timed out");
        }
        Object await() throws InterruptedException {
            waitForSettlement();
            if (error != null) throw new AssertionError(error);
            return value;
        }
    }

    private static class TokenEndpoint implements AutoCloseable {
        final ServerSocket server = new ServerSocket(0);
        final AtomicInteger requests = new AtomicInteger();
        volatile String captured;
        volatile Throwable failure;
        TokenEndpoint(boolean fail) throws Exception {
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
                    String response = fail ? "{\"error\":\"invalid_grant\"}" :
                            "{\"access_token\":\"fixture-access-token\",\"token_type\":\"Bearer\",\"expires_in\":3600}";
                    byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                    socket.getOutputStream().write(("HTTP/1.1 " + (fail ? "400 Bad Request" : "200 OK") +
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
