package com.chess.lanzoutool;

import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

public class MainActivity extends AppCompatActivity {
    private static final String DEFAULT_SHARE_URL = "https://wwaud.lanzoul.com/i5pzl3hg9i6f";
    private static final String DOWNLOAD_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/131.0.0.0 Mobile Safari/537.36";
    private static final int MAX_TEXT_RESPONSE_BYTES = 256 * 1024;
    private static final int MAX_CHALLENGE_RETRY = 3;
    private static final int MAX_VERIFY_AJAX_TRY = 2;
    private static final int[] ACW_PERM = {
            15, 35, 29, 24, 33, 16, 1, 38, 10, 9,
            19, 31, 40, 27, 22, 23, 25, 13, 6, 11,
            39, 18, 20, 8, 14, 21, 32, 26, 2, 30,
            7, 4, 17, 5, 3, 28, 34, 37, 12, 36
    };
    private static final String ACW_XOR_KEY = "3000176000856006061501533003690027800375";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private EditText urlInput;
    private EditText fileNameInput;
    private Button startButton;
    private ProgressBar progressBar;
    private TextView statusView;
    private TextView logView;
    private volatile boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(14), dp(14), dp(14));
        root.setBackgroundColor(0xFFF3F5F7);

        TextView title = new TextView(this);
        title.setText("蓝奏直链下载器");
        title.setTextColor(0xFF101010);
        title.setTextSize(20f);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        titleLp.bottomMargin = dp(12);
        root.addView(title, titleLp);

        urlInput = new EditText(this);
        urlInput.setHint("蓝奏分享链接");
        urlInput.setText(DEFAULT_SHARE_URL);
        urlInput.setSingleLine(true);
        root.addView(urlInput, fullWidthLp(dp(10)));

        fileNameInput = new EditText(this);
        fileNameInput.setHint("保存文件名(可空，默认自动识别)");
        fileNameInput.setSingleLine(true);
        fileNameInput.setInputType(InputType.TYPE_CLASS_TEXT);
        root.addView(fileNameInput, fullWidthLp(dp(10)));

        startButton = new Button(this);
        startButton.setText("解析并下载");
        startButton.setAllCaps(false);
        startButton.setOnClickListener(v -> startDownload());
        root.addView(startButton, fullWidthLp(dp(10)));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        root.addView(progressBar, fullWidthLp(dp(8)));

        statusView = new TextView(this);
        statusView.setText("状态：待机");
        statusView.setTextColor(0xFF202020);
        statusView.setTextSize(14f);
        root.addView(statusView, fullWidthLp(dp(10)));

        TextView logTitle = new TextView(this);
        logTitle.setText("运行日志");
        logTitle.setTextColor(0xFF202020);
        logTitle.setTextSize(15f);
        root.addView(logTitle, fullWidthLp(dp(6)));

        ScrollView logScroll = new ScrollView(this);
        logScroll.setFillViewport(true);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        );
        logScroll.setLayoutParams(scrollLp);

        logView = new TextView(this);
        logView.setTextColor(0xFF39424E);
        logView.setTextSize(13f);
        logView.setText("等待开始...\n");
        logView.setTextIsSelectable(true);
        logScroll.addView(logView, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT
        ));
        root.addView(logScroll);

        setContentView(root);
    }

    private void startDownload() {
        if (busy) {
            return;
        }
        String shareUrl = safeTrim(urlInput.getText() == null ? null : urlInput.getText().toString());
        if (shareUrl.isEmpty() || !shareUrl.startsWith("http")) {
            Toast.makeText(this, "请输入有效的蓝奏链接", Toast.LENGTH_SHORT).show();
            return;
        }
        busy = true;
        startButton.setEnabled(false);
        progressBar.setProgress(0);
        logView.setText("");

        new Thread(() -> {
            try {
                updateProgress(3, "解析分享页...");
                appendLog("分享链接: " + shareUrl);
                SimpleCookieStore cookies = new SimpleCookieStore();
                ResolvedDownloadLink downloadLink = resolveLanzouZipDirectUrl(shareUrl, cookies);
                appendLog("解析结果: " + downloadLink.url);

                String desired = safeTrim(fileNameInput.getText() == null ? null : fileNameInput.getText().toString());
                String outName = resolveOutputName(desired, downloadLink.url);
                File outputDir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                if (outputDir == null) {
                    outputDir = new File(getFilesDir(), "downloads");
                }
                File targetDir = new File(outputDir, "lanzou");
                if (!targetDir.exists() && !targetDir.mkdirs()) {
                    throw new RuntimeException("无法创建下载目录: " + targetDir.getAbsolutePath());
                }
                File outFile = uniqueFile(targetDir, outName);
                appendLog("保存路径: " + outFile.getAbsolutePath());

                updateProgress(12, "下载文件中...");
                downloadBinaryFile(downloadLink, cookies, outFile);

                updateProgress(100, "下载完成");
                appendLog("完成: " + outFile.getAbsolutePath());
                File finalOutFile = outFile;
                mainHandler.post(() -> Toast.makeText(
                        MainActivity.this,
                        "下载完成: " + finalOutFile.getName(),
                        Toast.LENGTH_LONG
                ).show());
            } catch (Throwable e) {
                String message = safeTrim(e.getMessage());
                if (message.isEmpty()) {
                    message = e.getClass().getSimpleName();
                }
                appendLog("失败: " + message);
                updateProgress(progressBar.getProgress(), "失败: " + message);
                String toast = message;
                mainHandler.post(() -> Toast.makeText(MainActivity.this, "下载失败: " + toast, Toast.LENGTH_LONG).show());
            } finally {
                mainHandler.post(() -> startButton.setEnabled(true));
                busy = false;
            }
        }).start();
    }

    private LinearLayout.LayoutParams fullWidthLp(int marginBottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(marginBottomDp);
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }

    private void updateProgress(int percent, String status) {
        int fixedPercent = Math.max(0, Math.min(100, percent));
        String fixedStatus = status == null ? "" : status;
        mainHandler.post(() -> {
            progressBar.setProgress(fixedPercent);
            statusView.setText("状态：" + fixedStatus);
        });
    }

    private void appendLog(String text) {
        String line = text == null ? "" : text;
        mainHandler.post(() -> {
            logView.append(line);
            logView.append("\n");
        });
    }

    private String resolveOutputName(String desiredName, String finalUrl) {
        if (!TextUtils.isEmpty(desiredName)) {
            return ensureZipSuffix(sanitizeFilename(desiredName));
        }
        if (!TextUtils.isEmpty(finalUrl)) {
            try {
                URL parsed = new URL(finalUrl);
                String path = parsed.getPath();
                if (!TextUtils.isEmpty(path)) {
                    int idx = path.lastIndexOf('/');
                    String raw = idx >= 0 ? path.substring(idx + 1) : path;
                    if (!TextUtils.isEmpty(raw)) {
                        String name = URLDecoder.decode(raw, "UTF-8");
                        return ensureZipSuffix(sanitizeFilename(name));
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return "download_" + System.currentTimeMillis() + ".zip";
    }

    private String sanitizeFilename(String name) {
        String safe = safeTrim(name).replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.isEmpty()) {
            safe = "download_" + System.currentTimeMillis();
        }
        return safe;
    }

    private String ensureZipSuffix(String name) {
        if (name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            return name;
        }
        return name + ".zip";
    }

    private File uniqueFile(File dir, String name) {
        File file = new File(dir, name);
        if (!file.exists()) {
            return file;
        }
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        int i = 2;
        while (true) {
            File candidate = new File(dir, base + "_" + i + ext);
            if (!candidate.exists()) {
                return candidate;
            }
            i++;
        }
    }

    private static class HttpTextResponse {
        final int code;
        final String finalUrl;
        final String body;
        final String contentType;

        HttpTextResponse(int code, String finalUrl, String body, String contentType) {
            this.code = code;
            this.finalUrl = finalUrl;
            this.body = body;
            this.contentType = contentType;
        }
    }

    private static class ResolvedDownloadLink {
        final String url;
        final String referer;

        ResolvedDownloadLink(String url, String referer) {
            this.url = url;
            this.referer = referer;
        }
    }

    private static class SimpleCookieStore {
        private final Map<String, Map<String, String>> cookiesByDomain = new HashMap<>();

        synchronized void storeFromHeaders(URL requestUrl, Map<String, List<String>> headers) {
            if (headers == null) {
                return;
            }
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey() == null || !"set-cookie".equalsIgnoreCase(entry.getKey())) {
                    continue;
                }
                for (String setCookie : entry.getValue()) {
                    if (setCookie == null || setCookie.trim().isEmpty()) {
                        continue;
                    }
                    String[] parts = setCookie.split(";");
                    if (parts.length == 0) {
                        continue;
                    }
                    String pair = parts[0].trim();
                    int eq = pair.indexOf('=');
                    if (eq <= 0) {
                        continue;
                    }
                    String name = pair.substring(0, eq).trim();
                    String value = pair.substring(eq + 1).trim();
                    String domain = requestUrl.getHost();
                    for (int i = 1; i < parts.length; i++) {
                        String attr = parts[i].trim();
                        int attrEq = attr.indexOf('=');
                        if (attrEq <= 0) {
                            continue;
                        }
                        String key = attr.substring(0, attrEq).trim();
                        if ("domain".equalsIgnoreCase(key)) {
                            domain = attr.substring(attrEq + 1).trim();
                        }
                    }
                    setCookie(domain, name, value);
                }
            }
        }

        synchronized void setCookie(String domain, String name, String value) {
            if (domain == null || name == null || value == null) {
                return;
            }
            domain = normalizeDomain(domain);
            if (domain.isEmpty()) {
                return;
            }
            Map<String, String> domainCookies = cookiesByDomain.get(domain);
            if (domainCookies == null) {
                domainCookies = new LinkedHashMap<>();
                cookiesByDomain.put(domain, domainCookies);
            }
            domainCookies.put(name, value);
        }

        synchronized String buildCookieHeader(URL url) {
            if (url == null) {
                return "";
            }
            String host = normalizeDomain(url.getHost());
            if (host.isEmpty()) {
                return "";
            }

            List<String> domains = new ArrayList<>(cookiesByDomain.keySet());
            Collections.sort(domains, (a, b) -> Integer.compare(a.length(), b.length()));
            Map<String, String> merged = new LinkedHashMap<>();
            for (String domain : domains) {
                if (host.equals(domain) || host.endsWith("." + domain)) {
                    Map<String, String> values = cookiesByDomain.get(domain);
                    if (values != null) {
                        merged.putAll(values);
                    }
                }
            }

            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> entry : merged.entrySet()) {
                if (sb.length() > 0) {
                    sb.append("; ");
                }
                sb.append(entry.getKey()).append("=").append(entry.getValue());
            }
            return sb.toString();
        }

        private String normalizeDomain(String domain) {
            if (domain == null) {
                return "";
            }
            domain = domain.trim().toLowerCase(Locale.ROOT);
            while (domain.startsWith(".")) {
                domain = domain.substring(1);
            }
            return domain;
        }
    }

    private ResolvedDownloadLink resolveLanzouZipDirectUrl(String shareUrl, SimpleCookieStore cookies) throws Exception {
        HttpTextResponse shareResp = getTextWithChallenge(shareUrl, null, cookies, MAX_CHALLENGE_RETRY);
        String shareBody = shareResp.body == null ? "" : shareResp.body;

        String iframeSrc = findFirst(shareBody, "<iframe[^>]+src=[\"']([^\"']+)[\"']");
        if (iframeSrc != null) {
            appendLog("结构: iframe");
            HttpTextResponse fnResp = getTextWithChallenge(
                    toAbsoluteUrl(shareResp.finalUrl, iframeSrc), shareResp.finalUrl, cookies, MAX_CHALLENGE_RETRY);
            String fnBody = fnResp.body == null ? "" : fnResp.body;

            List<String> ajaxCandidates = findAll(fnBody, "url\\s*:\\s*['\"](/ajaxm\\.php\\?file[^'\"]+)['\"]");
            if (ajaxCandidates.isEmpty()) {
                throw new RuntimeException("未找到蓝奏 ajaxm 参数");
            }
            String ajaxPath = ajaxCandidates.get(ajaxCandidates.size() - 1);
            String ajaxData = findFirst(fnBody, "var\\s+ajaxdata\\s*=\\s*['\"]([^'\"]+)['\"]");
            String wpSign = findFirst(fnBody, "var\\s+wp_sign\\s*=\\s*['\"]([^'\"]+)['\"]");
            String kdns = findFirst(fnBody, "var\\s+kdns\\s*=\\s*['\"]?([0-9]+)['\"]?");
            if (ajaxData == null || wpSign == null) {
                throw new RuntimeException("未找到蓝奏签名参数");
            }
            if (kdns == null) {
                kdns = "1";
            }

            Map<String, String> form = new LinkedHashMap<>();
            form.put("action", "downprocess");
            form.put("websignkey", ajaxData);
            form.put("signs", ajaxData);
            form.put("sign", wpSign);
            form.put("websign", "");
            form.put("kd", kdns);
            form.put("ves", "1");

            Map<String, String> headers = new HashMap<>();
            headers.put("Origin", originOf(fnResp.finalUrl));
            headers.put("X-Requested-With", "XMLHttpRequest");
            HttpTextResponse ajaxResp = postFormWithChallenge(
                    toAbsoluteUrl(fnResp.finalUrl, ajaxPath), fnResp.finalUrl, cookies, form, headers, MAX_CHALLENGE_RETRY);

            JSONObject json = new JSONObject(ajaxResp.body);
            if (json.optInt("zt", 0) != 1) {
                throw new RuntimeException("蓝奏返回状态异常");
            }
            String dom = json.optString("dom", "");
            String urlPart = json.optString("url", "");
            if (dom.isEmpty() || urlPart.isEmpty()) {
                throw new RuntimeException("蓝奏下载地址为空");
            }
            String verifyUrl = dom.replaceAll("/+$", "") + "/file/" + urlPart.replaceFirst("^/+", "");
            return resolveFinalDownloadUrl(verifyUrl, fnResp.finalUrl, cookies);
        }

        String downUrl = findFirst(shareBody, "href=[\"']([^\"']+)[\"']\\s+id=[\"']downurl[\"']");
        if (downUrl != null || shareBody.contains("var lanosso")) {
            appendLog("结构: tp");
            HttpTextResponse tpResp = shareResp;
            if (downUrl != null) {
                tpResp = getTextWithChallenge(
                        toAbsoluteUrl(shareResp.finalUrl, downUrl), shareResp.finalUrl, cookies, MAX_CHALLENGE_RETRY);
            }
            String tpBody = tpResp.body == null ? "" : tpResp.body;
            String vkjxld = findFirst(tpBody, "var\\s+vkjxld\\s*=\\s*['\"]([^'\"]+)['\"]");
            String hyggid = findFirst(tpBody, "var\\s+hyggid\\s*=\\s*['\"]([^'\"]+)['\"]");
            String lanosso = findFirst(tpBody, "var\\s+lanosso\\s*=\\s*['\"]([^'\"]*)['\"]");
            if (vkjxld == null || hyggid == null) {
                throw new RuntimeException("tp 页面缺少下载参数");
            }
            if (lanosso == null) {
                lanosso = "";
            }
            String verifyUrl = vkjxld + hyggid + lanosso;
            return resolveFinalDownloadUrl(verifyUrl, tpResp.finalUrl, cookies);
        }

        throw new RuntimeException("无法识别蓝奏页面结构");
    }

    private ResolvedDownloadLink resolveFinalDownloadUrl(String verifyUrl, String referer, SimpleCookieStore cookies) throws Exception {
        updateProgress(8, "处理中转验证页...");
        HttpTextResponse verifyResp = getTextWithChallenge(verifyUrl, referer, cookies, MAX_CHALLENGE_RETRY);
        String body = verifyResp.body == null ? "" : verifyResp.body;

        if (!isHtmlContentType(verifyResp.contentType)) {
            return new ResolvedDownloadLink(verifyResp.finalUrl, referer);
        }

        if (body.contains("ajax.php") && body.contains("'file'") && body.contains("'sign'")) {
            return resolveFinalUrlFromVerifyAjax(verifyResp, body, cookies);
        }

        String directZip = findFirst(body, "href=[\"']([^\"']+\\.zip[^\"']*)[\"']");
        if (directZip != null) {
            return new ResolvedDownloadLink(toAbsoluteUrl(verifyResp.finalUrl, directZip), verifyResp.finalUrl);
        }

        return new ResolvedDownloadLink(verifyResp.finalUrl, referer);
    }

    private ResolvedDownloadLink resolveFinalUrlFromVerifyAjax(HttpTextResponse verifyResp, String body,
                                                               SimpleCookieStore cookies) throws Exception {
        String ajaxPath = findFirst(body, "url\\s*:\\s*['\"]([^'\"]*ajax\\.php[^'\"]*)['\"]");
        if (ajaxPath == null) {
            ajaxPath = "ajax.php";
        }
        String ajaxUrl = toAbsoluteUrl(verifyResp.finalUrl, ajaxPath);

        String fileToken = findFirst(body, "'file'\\s*:\\s*'([^']+)'");
        String signToken = findFirst(body, "'sign'\\s*:\\s*'([^']+)'");
        if (fileToken == null || signToken == null) {
            throw new RuntimeException("中转验证页参数缺失");
        }

        int preferredEl = parseIntSafe(
                findFirst(body, "id\\s*=\\s*\"sub\"[^\\n\\r]*?down_r\\((\\d+)\\)"), 2);
        if (preferredEl < 1 || preferredEl > 3) {
            preferredEl = 2;
        }

        int[] order = preferredEl == 2 ? new int[]{2, 1} : new int[]{preferredEl, 2};
        Set<Integer> usedEl = new HashSet<>();
        for (int el : order) {
            if (usedEl.contains(el)) {
                continue;
            }
            usedEl.add(el);

            Map<String, String> form = new LinkedHashMap<>();
            form.put("file", fileToken);
            form.put("el", String.valueOf(el));
            form.put("sign", signToken);

            Map<String, String> headers = new HashMap<>();
            headers.put("Origin", originOf(verifyResp.finalUrl));
            headers.put("X-Requested-With", "XMLHttpRequest");
            HttpTextResponse ajaxResp = postFormWithChallenge(
                    ajaxUrl, verifyResp.finalUrl, cookies, form, headers, MAX_VERIFY_AJAX_TRY);

            JSONObject json;
            try {
                json = new JSONObject(ajaxResp.body);
            } catch (Exception e) {
                continue;
            }
            if (json.optInt("zt", 0) != 1) {
                continue;
            }
            String urlPart = json.optString("url", "");
            if (urlPart.isEmpty() || urlPart.contains("SignError")) {
                continue;
            }
            return new ResolvedDownloadLink(toAbsoluteUrl(verifyResp.finalUrl, urlPart), verifyResp.finalUrl);
        }

        throw new RuntimeException("蓝奏中转验证失败(SignError)");
    }

    private void downloadBinaryFile(ResolvedDownloadLink link, SimpleCookieStore cookies, File dest) throws Exception {
        String url = link.url;
        String referer = link.referer;

        for (int attempt = 0; attempt < MAX_CHALLENGE_RETRY; attempt++) {
            URL parsed = new URL(url);
            HttpURLConnection conn = (HttpURLConnection) parsed.openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(30000);
            conn.setReadTimeout(120000);
            conn.setRequestProperty("User-Agent", DOWNLOAD_USER_AGENT);
            conn.setRequestProperty("Accept", "*/*");
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
            if (referer != null && !referer.isEmpty()) {
                conn.setRequestProperty("Referer", referer);
            }
            String cookieHeader = cookies.buildCookieHeader(parsed);
            if (!cookieHeader.isEmpty()) {
                conn.setRequestProperty("Cookie", cookieHeader);
            }

            int code = conn.getResponseCode();
            cookies.storeFromHeaders(conn.getURL(), conn.getHeaderFields());
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (in == null) {
                throw new RuntimeException("下载响应为空");
            }

            String contentType = conn.getContentType();
            if (isHtmlContentType(contentType) || code >= 400) {
                String body = readTextBody(in, contentType, conn.getContentEncoding(), MAX_TEXT_RESPONSE_BYTES);
                conn.disconnect();
                String arg1 = findFirst(body, "var\\s+arg1='([0-9A-Fa-f]+)'");
                if (arg1 != null) {
                    cookies.setCookie(parsed.getHost(), "acw_sc__v2", solveAcwScV2(arg1));
                    continue;
                }
                throw new RuntimeException("下载链接未返回文件数据");
            }

            int totalSize = conn.getContentLength();
            try (InputStream dataIn = in; OutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[8192];
                int len;
                long downloaded = 0;
                while ((len = dataIn.read(buf)) > 0) {
                    out.write(buf, 0, len);
                    downloaded += len;
                    if (totalSize > 0) {
                        int percent = 12 + (int) ((88L * downloaded) / totalSize);
                        updateProgress(Math.max(12, Math.min(100, percent)), "下载文件中...");
                    }
                }
            } finally {
                conn.disconnect();
            }
            return;
        }
        throw new RuntimeException("下载失败：遇到连续风控挑战");
    }

    private HttpTextResponse getTextWithChallenge(String url, String referer, SimpleCookieStore cookies,
                                                  int maxTry) throws Exception {
        HttpTextResponse resp = null;
        for (int i = 0; i < maxTry; i++) {
            resp = requestText("GET", url, referer, cookies, null, null, null);
            String arg1 = findFirst(resp.body, "var\\s+arg1='([0-9A-Fa-f]+)'");
            if (arg1 == null) {
                return resp;
            }
            URL finalUrl = new URL(resp.finalUrl);
            cookies.setCookie(finalUrl.getHost(), "acw_sc__v2", solveAcwScV2(arg1));
        }
        if (resp != null) {
            return resp;
        }
        throw new RuntimeException("请求失败");
    }

    private HttpTextResponse postFormWithChallenge(String url, String referer, SimpleCookieStore cookies,
                                                   Map<String, String> formData, Map<String, String> extraHeaders,
                                                   int maxTry) throws Exception {
        HttpTextResponse resp = null;
        String body = encodeForm(formData);
        for (int i = 0; i < maxTry; i++) {
            resp = requestText("POST", url, referer, cookies, body,
                    "application/x-www-form-urlencoded; charset=UTF-8", extraHeaders);
            String arg1 = findFirst(resp.body, "var\\s+arg1='([0-9A-Fa-f]+)'");
            if (arg1 == null) {
                return resp;
            }
            URL finalUrl = new URL(resp.finalUrl);
            cookies.setCookie(finalUrl.getHost(), "acw_sc__v2", solveAcwScV2(arg1));
        }
        if (resp != null) {
            return resp;
        }
        throw new RuntimeException("请求失败");
    }

    private HttpTextResponse requestText(String method, String urlStr, String referer, SimpleCookieStore cookies,
                                         String body, String contentType, Map<String, String> extraHeaders) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(60000);
        conn.setRequestMethod(method);
        conn.setRequestProperty("User-Agent", DOWNLOAD_USER_AGENT);
        conn.setRequestProperty("Accept", "*/*");
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
        if (referer != null && !referer.isEmpty()) {
            conn.setRequestProperty("Referer", referer);
        }
        String cookieHeader = cookies.buildCookieHeader(url);
        if (!cookieHeader.isEmpty()) {
            conn.setRequestProperty("Cookie", cookieHeader);
        }
        if (extraHeaders != null) {
            for (Map.Entry<String, String> entry : extraHeaders.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                conn.setRequestProperty(entry.getKey(), entry.getValue());
            }
        }
        if ("POST".equalsIgnoreCase(method)) {
            conn.setDoOutput(true);
            if (contentType != null) {
                conn.setRequestProperty("Content-Type", contentType);
            }
            byte[] bodyBytes = body == null ? new byte[0] : body.getBytes("UTF-8");
            conn.setFixedLengthStreamingMode(bodyBytes.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(bodyBytes);
            }
        }

        int code = conn.getResponseCode();
        cookies.storeFromHeaders(conn.getURL(), conn.getHeaderFields());
        InputStream raw = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = raw == null ? "" : readTextBody(
                raw, conn.getContentType(), conn.getContentEncoding(), MAX_TEXT_RESPONSE_BYTES);
        String finalUrl = conn.getURL().toString();
        String finalType = conn.getContentType();
        conn.disconnect();
        return new HttpTextResponse(code, finalUrl, text, finalType);
    }

    private String encodeForm(Map<String, String> formData) throws Exception {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, String> entry : formData.entrySet()) {
            if (!first) {
                sb.append("&");
            }
            first = false;
            sb.append(URLEncoder.encode(entry.getKey(), "UTF-8"));
            sb.append("=");
            sb.append(URLEncoder.encode(entry.getValue(), "UTF-8"));
        }
        return sb.toString();
    }

    private String readTextBody(InputStream raw, String contentType, String contentEncoding, int maxBytes) throws Exception {
        InputStream in = raw;
        if (contentEncoding != null && contentEncoding.toLowerCase(Locale.ROOT).contains("gzip")) {
            in = new GZIPInputStream(raw);
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int len;
        int total = 0;
        while ((len = in.read(buf)) > 0) {
            if (maxBytes > 0) {
                int remain = maxBytes - total;
                if (remain <= 0) {
                    break;
                }
                int writeLen = Math.min(len, remain);
                bos.write(buf, 0, writeLen);
                total += writeLen;
                if (writeLen < len) {
                    break;
                }
            } else {
                bos.write(buf, 0, len);
            }
        }
        String charset = findFirst(contentType == null ? "" : contentType, "charset=([A-Za-z0-9_\\-]+)");
        if (charset == null || charset.trim().isEmpty()) {
            charset = "UTF-8";
        }
        return bos.toString(charset);
    }

    private boolean isHtmlContentType(String contentType) {
        if (contentType == null) {
            return false;
        }
        return contentType.toLowerCase(Locale.ROOT).contains("text/html");
    }

    private String originOf(String url) throws Exception {
        URL parsed = new URL(url);
        StringBuilder sb = new StringBuilder();
        sb.append(parsed.getProtocol()).append("://").append(parsed.getHost());
        int port = parsed.getPort();
        if (port > 0 && port != parsed.getDefaultPort()) {
            sb.append(":").append(port);
        }
        return sb.toString();
    }

    private String toAbsoluteUrl(String base, String maybeRelative) throws Exception {
        if (maybeRelative == null) {
            return null;
        }
        maybeRelative = maybeRelative.replace("&amp;", "&");
        return new URL(new URL(base), maybeRelative).toString();
    }

    private String findFirst(String text, String regex) {
        if (text == null) {
            return null;
        }
        Matcher matcher = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private List<String> findAll(String text, String regex) {
        List<String> result = new ArrayList<>();
        if (text == null) {
            return result;
        }
        Matcher matcher = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(text);
        while (matcher.find()) {
            result.add(matcher.group(1));
        }
        return result;
    }

    private int parseIntSafe(String value, int defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return defaultValue;
        }
    }

    private String solveAcwScV2(String arg1) {
        if (arg1 == null || arg1.length() < ACW_PERM.length) {
            throw new IllegalArgumentException("arg1 无效");
        }
        char[] mapped = new char[ACW_PERM.length];
        for (int i = 0; i < ACW_PERM.length; i++) {
            int sourceIndex = ACW_PERM[i] - 1;
            if (sourceIndex >= 0 && sourceIndex < arg1.length()) {
                mapped[i] = arg1.charAt(sourceIndex);
            }
        }
        String shuffled = new String(mapped);
        StringBuilder out = new StringBuilder();
        int max = Math.min(shuffled.length(), ACW_XOR_KEY.length());
        for (int i = 0; i + 1 < max; i += 2) {
            int a = Integer.parseInt(shuffled.substring(i, i + 2), 16);
            int b = Integer.parseInt(ACW_XOR_KEY.substring(i, i + 2), 16);
            out.append(String.format(Locale.US, "%02x", a ^ b));
        }
        return out.toString();
    }
}
