package com.almontaqa.app;

import androidx.annotation.NonNull;

import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;

public final class OkHttpDownloader extends Downloader {

    public static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static volatile OkHttpDownloader instance;
    private final OkHttpClient client;

    private OkHttpDownloader() {
        this.client = new OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();
    }

    public static OkHttpDownloader getInstance() {
        if (instance == null) {
            synchronized (OkHttpDownloader.class) {
                if (instance == null) {
                    instance = new OkHttpDownloader();
                }
            }
        }
        return instance;
    }

    public OkHttpClient getClient() {
        return client;
    }

    @Override
    public Response execute(@NonNull Request request) throws IOException, ReCaptchaException {
        String httpMethod = request.httpMethod();
        String url = request.url();
        Map<String, List<String>> headers = request.headers();
        byte[] dataToSend = request.dataToSend();

        RequestBody requestBody = null;
        if (dataToSend != null) {
            requestBody = RequestBody.create(dataToSend, null);
        } else if ("POST".equalsIgnoreCase(httpMethod) || "PUT".equalsIgnoreCase(httpMethod)) {
            requestBody = RequestBody.create(new byte[0], null);
        }

        okhttp3.Request.Builder builder = new okhttp3.Request.Builder()
            .method(httpMethod, requestBody)
            .url(url);

        boolean hasUserAgent = false;
        if (headers != null) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                String name = entry.getKey();
                if (name == null) continue;
                if ("User-Agent".equalsIgnoreCase(name)) {
                    hasUserAgent = true;
                }
                List<String> values = entry.getValue();
                if (values == null) continue;
                if (values.size() > 1) {
                    builder.removeHeader(name);
                    for (String val : values) {
                        if (val != null) builder.addHeader(name, val);
                    }
                } else if (values.size() == 1 && values.get(0) != null) {
                    builder.header(name, values.get(0));
                }
            }
        }
        if (!hasUserAgent) {
            builder.header("User-Agent", USER_AGENT);
        }

        try (okhttp3.Response response = client.newCall(builder.build()).execute()) {
            int code = response.code();
            if (code == 429) {
                throw new ReCaptchaException("reCaptcha Challenge requested", url);
            }
            ResponseBody body = response.body();
            String bodyString = body != null ? body.string() : null;
            String latestUrl = response.request().url().toString();
            return new Response(
                code,
                response.message(),
                response.headers().toMultimap(),
                bodyString,
                latestUrl
            );
        }
    }
}
