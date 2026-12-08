package dev.archiveflow;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.TimeUnit;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import okhttp3.*;
import org.json.*;

final class Server {
    final SharedPreferences prefs;
    Server(Context context) { prefs = context.getSharedPreferences("connection", Context.MODE_PRIVATE); }
    String base() { return prefs.getString("url", ""); }
    private SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore"); store.load(null);
        if (!store.containsAlias("archiveflow")) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder("archiveflow", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            generator.generateKey();
        }
        return (SecretKey) store.getKey("archiveflow", null);
    }
    String token() {
        try {
            String encrypted = prefs.getString("secret", ""); if (encrypted.isEmpty()) return "";
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(prefs.getString("iv", ""), Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) { return ""; }
    }
    void save(String address, String token) throws Exception {
        HttpUrl url = HttpUrl.parse(address.trim());
        if (url == null || !url.username().isEmpty() || !url.password().isEmpty() || url.query() != null || url.fragment() != null)
            throw new IllegalArgumentException("Enter a server URL such as https://archive.example.com");
        if (token.trim().isEmpty()) throw new IllegalArgumentException("Enter your TubeArchivist API token");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key());
        String secret = Base64.encodeToString(cipher.doFinal(token.trim().getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
        prefs.edit().putString("url", url.toString().replaceAll("/+$", ""))
            .putString("secret", secret).putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)).apply();
    }
    String resolve(String path) {
        HttpUrl root = HttpUrl.parse(base() + "/");
        HttpUrl result = root == null ? null : root.resolve(path);
        if (result == null) throw new IllegalArgumentException("Invalid media URL");
        if (!sameOrigin(result, root)) throw new IllegalArgumentException("Server returned media on another host");
        return result.toString();
    }
    static boolean sameOrigin(HttpUrl a, HttpUrl b) {
        return a != null && b != null && a.host().equals(b.host()) && a.port() == b.port() && a.scheme().equals(b.scheme());
    }
    OkHttpClient client() {
        return new OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
            .addNetworkInterceptor(chain -> {
                Request request = chain.request();
                HttpUrl origin = HttpUrl.parse(base()); String secret = token();
                if (!sameOrigin(request.url(), origin)) throw new java.io.IOException("Blocked cross-origin request");
                return chain.proceed(request.newBuilder().header("Authorization", "Token " + secret).build());
            }).build();
    }
    JSONObject get(String path) throws Exception {
        try (Response response = client().newCall(new Request.Builder().url(resolve(path)).build()).execute()) {
            if (!response.isSuccessful()) throw new java.io.IOException(response.code() == 401 || response.code() == 403
                ? "Authentication failed. Check the API token and proxy settings." : "Server returned HTTP " + response.code());
            Object json = new JSONTokener(response.body().string()).nextValue();
            if (json instanceof JSONArray) return new JSONObject().put("data", json);
            if (!(json instanceof JSONObject)) throw new java.io.IOException("Expected JSON from TubeArchivist");
            return (JSONObject) json;
        }
    }
}
