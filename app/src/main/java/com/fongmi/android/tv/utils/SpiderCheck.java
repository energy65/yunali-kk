package com.fongmi.android.tv.utils;

import android.text.TextUtils;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.api.Decoder;
import com.fongmi.android.tv.api.SiteApi;
import com.fongmi.android.tv.api.loader.BaseLoader;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.setting.CustomSiteSetting;
import com.github.catvod.crawler.Spider;
import com.github.catvod.utils.Json;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.Util;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class SpiderCheck {

    private static final String KEYWORD_DEFAULT = "我";

    public static class CheckResult {

        private final boolean success;
        private final String message;
        private final List<Site> sites;

        private CheckResult(boolean success, String message, List<Site> sites) {
            this.success = success;
            this.message = message;
            this.sites = sites;
        }

        public static CheckResult fail(String message) {
            return new CheckResult(false, message, new ArrayList<>());
        }

        public static CheckResult ok(String message, List<Site> sites) {
            return new CheckResult(true, message, sites);
        }

        public boolean isSuccess() {
            return success;
        }

        public String getMessage() {
            return message;
        }

        public List<Site> getSites() {
            return sites;
        }
    }

    public static CheckResult check(String script, String name, String ext, String keyword) {
        String input = script == null ? "" : script.trim();
        if (TextUtils.isEmpty(input)) return CheckResult.fail("请先填写脚本地址或选择本地文件");
        String key = TextUtils.isEmpty(keyword) ? KEYWORD_DEFAULT : keyword.trim();
        try {
            if (isJson(input)) return checkJson(input, key);
            Site site = buildSite(input, name, ext);
            if (site == null) return CheckResult.fail("仅支持 .js / .py / .json 脚本");
            String error = testSite(site, key);
            if (error != null) return CheckResult.fail(error);
            List<Site> sites = new ArrayList<>();
            sites.add(site);
            return CheckResult.ok("检测通过", sites);
        } catch (Throwable e) {
            return CheckResult.fail(describe(e));
        }
    }

    private static boolean isJson(String input) {
        String value = input.toLowerCase(Locale.ROOT);
        int index = value.indexOf('?');
        if (index >= 0) value = value.substring(0, index);
        return value.endsWith(".json");
    }

    private static Site buildSite(String input, String name, String ext) {
        String api = portable(input);
        if (api == null) return null;
        String lower = api.toLowerCase(Locale.ROOT);
        if (!lower.contains(".js") && !lower.contains(".py")) return null;
        String extend = ext == null ? "" : ext.trim();
        Site site = new Site();
        site.setKey("custom_" + Util.md5(api + "|" + extend));
        site.setName(TextUtils.isEmpty(name) ? UrlUtil.getName(input) : name.trim());
        site.setType(3);
        site.setApi(api);
        site.setExt(extend);
        return site;
    }

    private static CheckResult checkJson(String input, String keyword) {
        String url = fetchUrl(input);
        if (url == null) return CheckResult.fail("找不到本地 json 文件");
        JsonObject object;
        try {
            JsonElement element = Json.parse(Decoder.getJson(url, "SpiderCheck"));
            if (!element.isJsonObject()) return CheckResult.fail("json 格式不正确");
            object = element.getAsJsonObject();
        } catch (Throwable e) {
            return CheckResult.fail("json 解析失败：" + describe(e));
        }
        if (object.has("urls")) return CheckResult.fail("暂不支持 urls 型配置");
        String spider = Json.safeString(object, "spider");
        List<JsonElement> elements = new ArrayList<>();
        if (object.has("sites") && object.get("sites").isJsonArray()) elements.addAll(Json.safeListElement(object, "sites"));
        else if (object.has("api")) elements.add(object);
        if (elements.isEmpty()) return CheckResult.fail("json 中没有可检测的站点");
        List<Site> passed = new ArrayList<>();
        String firstError = "";
        for (JsonElement element : elements) {
            Site site = Site.objectFrom(element, spider);
            if (site.isEmpty()) continue;
            if (TextUtils.isEmpty(site.getKey())) site.setKey("custom_" + Util.md5(site.getApi() + "|" + site.getExt()));
            if (TextUtils.isEmpty(site.getName())) site.setName(site.getKey());
            String error = testSite(site, keyword);
            if (error == null) passed.add(site);
            else if (firstError.isEmpty()) firstError = site.getName() + "：" + error;
        }
        if (passed.isEmpty()) return CheckResult.fail(TextUtils.isEmpty(firstError) ? "没有可用的站点" : firstError);
        return CheckResult.ok("检测通过 " + passed.size() + " 个站点", passed);
    }

    private static String testSite(Site site, String keyword) {
        int type = site.getType();
        if (type == 3) return testSpider(site, keyword);
        if (type == 0 || type == 1 || type == 4) return testHttp(site, keyword);
        return "不支持的站点类型";
    }

    private static String testSpider(Site site, String keyword) {
        String api = CustomSiteSetting.resolve(site.getApi());
        String lower = api.toLowerCase(Locale.ROOT);
        Spider spider = null;
        try {
            if (lower.contains(".js")) spider = new com.fongmi.quickjs.crawler.Loader().spider(api, BaseLoader.get().dex(site.getJar()));
            else if (lower.contains(".py")) spider = new com.fongmi.chaquo.Loader().spider(api);
            else return "不支持的爬虫脚本";
            spider.siteKey = site.getKey();
            spider.init(App.get(), site.getExt());
            String home = spider.homeContent(true);
            Result homeResult = Result.fromJson(home);
            if (TextUtils.isEmpty(home) || (homeResult.getTypes().isEmpty() && homeResult.getList().isEmpty())) return "首页无有效数据";
            String search = spider.searchContent(keyword, true);
            if (TextUtils.isEmpty(search) || Result.fromJson(search).getList().isEmpty()) return "搜索无有效结果";
            return null;
        } catch (Throwable e) {
            return describe(e);
        } finally {
            if (spider != null) {
                try {
                    spider.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String testHttp(Site site, String keyword) {
        try {
            Result home = SiteApi.homeContent(site);
            if (home.getTypes().isEmpty() && home.getList().isEmpty()) return "首页无有效数据";
            if (SiteApi.searchContent(site, keyword, true, "1").getList().isEmpty()) return "搜索无有效结果";
            return null;
        } catch (Throwable e) {
            return describe(e);
        }
    }

    private static String portable(String input) {
        String value = input.trim();
        if (value.startsWith("http") || value.startsWith("assets")) return value;
        File file = localFile(value);
        return file == null ? null : localApi(file);
    }

    private static String fetchUrl(String input) {
        String value = input.trim();
        if (value.startsWith("http") || value.startsWith("assets")) return UrlUtil.convert(value);
        File file = localFile(value);
        return file == null ? null : UrlUtil.convert(localApi(file));
    }

    private static File localFile(String value) {
        String path = value;
        if (path.startsWith("file:")) {
            path = path.substring("file:".length());
            if (path.startsWith("//")) path = path.substring(2);
            else if (path.startsWith("/")) path = path.substring(1);
        }
        File file = new File(path);
        if (!file.exists() && !path.startsWith("/")) file = new File(Path.root(), path);
        return file.exists() ? file : null;
    }

    private static String localApi(File file) {
        String root = Path.rootPath();
        String absolute = file.getAbsolutePath();
        if (!absolute.startsWith(root)) {
            File dest = new File(Path.tv(), file.getName());
            Path.copy(file, dest);
            absolute = dest.getAbsolutePath();
        }
        String relative = absolute.substring(root.length()).replaceFirst("^/+", "");
        return "file://" + relative;
    }

    private static String describe(Throwable e) {
        String message = e == null ? "" : e.getMessage();
        if (TextUtils.isEmpty(message)) message = e == null ? "未知错误" : e.getClass().getSimpleName();
        return message.length() > 120 ? message.substring(0, 120) : message;
    }
}