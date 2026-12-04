package com.fongmi.android.tv.utils;

import android.text.TextUtils;

import com.github.catvod.net.OkHttp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 影视脚本生成器：输入站点地址，抓取首页并分析结构，
 * 一键生成可供 TVBox 使用的 py / js / json 脚本。
 */
public class SpiderGenerate {

    public static final String FORMAT_PY = "py";
    public static final String FORMAT_JS = "js";
    public static final String FORMAT_JSON = "json";

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static final String[] VERIFY_KEYWORDS = {
            "just a moment", "verify you are human", "checking your browser",
            "cf-browser-verification", "challenge-platform", "cf_chl_opt",
            "turnstile", "hcaptcha", "g-recaptcha", "enable javascript and cookies",
            "人机验证", "请完成安全验证", "安全验证", "访问验证",
            "attention required", "access denied", "security check"
    };

    public static class GenerateResult {

        private final boolean success;
        private final boolean needVerify;
        private final String message;
        private final String script;
        private final String name;
        private final String format;

        private GenerateResult(boolean success, boolean needVerify, String message, String script, String name, String format) {
            this.success = success;
            this.needVerify = needVerify;
            this.message = message;
            this.script = script;
            this.name = name;
            this.format = format;
        }

        public static GenerateResult fail(String message) {
            return new GenerateResult(false, false, message, null, null, null);
        }

        public static GenerateResult verify() {
            return new GenerateResult(false, true, null, null, null, null);
        }

        public static GenerateResult ok(String script, String name, String format) {
            return new GenerateResult(true, false, null, script, name, format);
        }

        public boolean isSuccess() {
            return success;
        }

        public boolean isNeedVerify() {
            return needVerify;
        }

        public String getMessage() {
            return message;
        }

        public String getScript() {
            return script;
        }

        public String getName() {
            return name;
        }

        public String getFormat() {
            return format;
        }
    }

    public static GenerateResult generate(String url, String format) {
        String input = url == null ? "" : url.trim();
        if (TextUtils.isEmpty(input)) return GenerateResult.fail("empty");
        if (!input.startsWith("http")) input = "http://" + input;
        String html;
        try {
            html = OkHttp.string(input);
        } catch (Throwable e) {
            html = "";
        }
        if (TextUtils.isEmpty(html)) return GenerateResult.fail("fetch");
        if (needVerify(html)) return GenerateResult.verify();
        try {
            String origin = origin(input);
            String name = siteName(html, origin);
            Map<String, String> categories = extractCategories(html);
            String script;
            if (FORMAT_JSON.equals(format)) script = buildJson(input, origin, categories);
            else if (FORMAT_JS.equals(format)) script = buildJs(input, origin, name, categories);
            else script = buildPy(input, origin, name, categories);
            if (TextUtils.isEmpty(script)) return GenerateResult.fail("generate");
            return GenerateResult.ok(script, name, format);
        } catch (Throwable e) {
            return GenerateResult.fail(TextUtils.isEmpty(e.getMessage()) ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private static boolean needVerify(String html) {
        String lower = html.toLowerCase(Locale.ROOT);
        for (String keyword : VERIFY_KEYWORDS) if (lower.contains(keyword)) return true;
        return html.length() < 800 && lower.contains("cloudflare");
    }

    private static String origin(String url) {
        try {
            java.net.URI uri = java.net.URI.create(url);
            String origin = uri.getScheme() + "://" + uri.getHost();
            if (uri.getPort() > 0) origin += ":" + uri.getPort();
            return origin;
        } catch (Throwable e) {
            int index = url.indexOf("//");
            if (index < 0) return url;
            int slash = url.indexOf('/', index + 2);
            return slash < 0 ? url : url.substring(0, slash);
        }
    }

    private static String siteName(String html, String origin) {
        Matcher m = Pattern.compile("<title[^>]*>([^<]+)</title>", Pattern.CASE_INSENSITIVE).matcher(html);
        String title = "";
        if (m.find()) title = m.group(1).replaceAll("\\s+", " ").trim();
        for (String split : new String[]{"_", "|", "—", "–", "-"}) {
            int index = title.indexOf(split);
            if (index > 0) title = title.substring(0, index).trim();
        }
        if (TextUtils.isEmpty(title)) {
            try {
                title = java.net.URI.create(origin).getHost();
                if (title.startsWith("www.")) title = title.substring(4);
            } catch (Throwable e) {
                title = origin;
            }
        }
        return title.length() > 20 ? title.substring(0, 20) : title;
    }

    private static Map<String, String> extractCategories(String html) {
        Map<String, String> categories = new LinkedHashMap<>();
        Matcher m = Pattern.compile("<a[^>]+href=[\"']([^\"']+)[\"'][^>]*>([^<]{1,12})</a>", Pattern.CASE_INSENSITIVE).matcher(html);
        while (m.find()) {
            String href = m.group(1);
            String name = m.group(2).replaceAll("\\s+", "").trim();
            if (TextUtils.isEmpty(name)) continue;
            Matcher id = Pattern.compile("(?:vodtype|type|list|category|nav)/(\\d+)").matcher(href);
            if (!id.find()) continue;
            String typeId = id.group(1);
            if (categories.containsValue(name)) continue;
            if (name.matches("首页|登录|注册|更多|详情|下载|APP|app")) continue;
            categories.put(typeId, name);
            if (categories.size() >= 12) break;
        }
        return categories;
    }

    private static String categoriesJson(Map<String, String> categories) {
        if (categories.isEmpty()) {
            categories = new LinkedHashMap<>();
            categories.put("1", "电影");
            categories.put("2", "连续剧");
            categories.put("3", "综艺纪录");
            categories.put("4", "动漫");
        }
        return "\"" + String.join("#", categories.entrySet().stream().map(e -> e.getValue() + "$" + e.getKey()).toList()) + "#\"";
    }

    private static String categoriesPy(Map<String, String> categories) {
        if (categories.isEmpty()) {
            categories = new LinkedHashMap<>();
            categories.put("1", "电影");
            categories.put("2", "连续剧");
            categories.put("3", "综艺纪录");
            categories.put("4", "动漫");
        }
        StringBuilder builder = new StringBuilder("[");
        boolean first = true;
        for (Map.Entry<String, String> entry : categories.entrySet()) {
            if (!first) builder.append(", ");
            first = false;
            builder.append("{\"type_id\": \"").append(entry.getKey()).append("\", \"type_name\": \"").append(escapePy(entry.getValue())).append("\"}");
        }
        return builder.append("]").toString();
    }

    private static String escapePy(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String escapeJs(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    // ===================== json (XBPQ 规则) =====================

    private static String buildJson(String url, String origin, Map<String, String> categories) {
        StringBuilder b = new StringBuilder();
        b.append("{\n");
        b.append("    \"主页url\": \"").append(url).append("\",\n");
        b.append("    \"分类url\": \"").append(origin).append("/vodshow/{cateId}-{area}-{by}-{class}-{lang}----{catePg}---{year}.html\",\n");
        b.append("    \"分类\": ").append(categoriesJson(categories)).append(",\n");
        b.append("    \"剧情\": \"古代&现代&穿越&玄幻&都市&言情&喜剧&爱情&悬疑&动作&冒险&武侠&科幻&战争&剧情&动画\",\n");
        b.append("    \"数组\": \"p:div[class*=\\\"module-poster-items-base\\\"] a\",\n");
        b.append("    \"标题\": \"p:a->title\",\n");
        b.append("    \"副标题\": \"p:div[class*=\\\"module-item-cover\\\"]->text+p:div[class*=\\\"module-item-cover\\\"]->text[序号:2]\",\n");
        b.append("    \"图片\": \"p:img->data-original\",\n");
        b.append("    \"链接\": \"p:a->href\",\n");
        b.append("    \"影片状态\": \"更新：&&</div>\",\n");
        b.append("    \"影片年代\": \"p:div[class*=\\\"module-info-tag-link\\\"]->text\",\n");
        b.append("    \"影片类型\": \"p:div[class*=\\\"module-info-tag-link\\\"]->text[含序号:3]\",\n");
        b.append("    \"影片地区\": \"p:div[class*=\\\"module-info-tag-link\\\"]->text[含序号:2]\",\n");
        b.append("    \"导演\": \"p:div[class*=\\\"module-info-item\\\"] span->text[含序号:3][替换:导演：>>空]\",\n");
        b.append("    \"主演\": \"p:div[class*=\\\"module-info-item\\\"] span->text[含序号:4][替换:主演：>>空]\",\n");
        b.append("    \"简介\": \"p:div[class*=\\\"module-info-heading\\\"]->text\",\n");
        b.append("    \"线路数组\": \"p:div[class*=\\\"module-tab-items-box\\\"] div\",\n");
        b.append("    \"线路标题\": \"p:span->text+(+p:small->text+)\",\n");
        b.append("    \"播放数组\": \"p:div[class*=\\\"module-play-list\\\"]\",\n");
        b.append("    \"播放列表\": \"p:a\",\n");
        b.append("    \"播放标题\": \"p:span->text\",\n");
        b.append("    \"播放链接\": \"p:a->href\",\n");
        b.append("    \"搜索url\": \"").append(origin).append("/vodsearch/-------------.html?wd={wd}\",\n");
        b.append("    \"搜索数组\": \"p:div[class*=\\\"module-poster-items-base\\\"] a\",\n");
        b.append("    \"搜索标题\": \"p:a->title\",\n");
        b.append("    \"搜索图片\": \"p:img->data-original\",\n");
        b.append("    \"搜索链接\": \"p:a->href\"\n");
        b.append("}");
        return b.toString();
    }

    // ===================== py (纯标准库爬虫) =====================

    private static String buildPy(String url, String origin, String name, Map<String, String> categories) {
        StringBuilder b = new StringBuilder();
        b.append("#!/usr/bin/env python3\n");
        b.append("# -*- coding: utf-8 -*-\n");
        b.append("\"\"\"\n");
        b.append(name).append(" TVBox Python Spider (自动生成)\n");
        b.append("站点地址: ").append(url).append("\n");
        b.append("仅使用Python标准库，无需安装第三方包\n");
        b.append("\"\"\"\n\n");
        b.append("import re\n");
        b.append("import json\n");
        b.append("import ssl\n");
        b.append("import urllib.request\n");
        b.append("import urllib.parse\n");
        b.append("import html as html_mod\n\n");
        b.append("try:\n");
        b.append("    from base.spider import Spider as BaseSpider\n");
        b.append("except ImportError:\n");
        b.append("    class BaseSpider:\n");
        b.append("        def init(self, extend=\"\"): pass\n");
        b.append("        def getName(self): return \"\"\n");
        b.append("        def homeContent(self, filter): return {}\n");
        b.append("        def homeVideoContent(self): return {}\n");
        b.append("        def categoryContent(self, tid, pg, filter, extend): return {}\n");
        b.append("        def detailContent(self, ids): return {}\n");
        b.append("        def searchContent(self, key, quick, pg=\"1\"): return {}\n");
        b.append("        def playerContent(self, flag, id, vipFlags): return {}\n\n\n");
        b.append("class Spider(BaseSpider):\n");
        b.append("    NAME = \"").append(escapePy(name)).append("\"\n");
        b.append("    BASE_URL = \"").append(origin).append("\"\n");
        b.append("    UA = \"").append(UA).append("\"\n\n");
        b.append("    CATEGORIES = ").append(categoriesPy(categories)).append("\n\n");
        b.append("    def init(self, extend=\"\"):\n");
        b.append("        pass\n\n");
        b.append("    def getName(self):\n");
        b.append("        return self.NAME\n\n");
        b.append("    def getHtml(self, url):\n");
        b.append("        try:\n");
        b.append("            ctx = ssl.create_default_context()\n");
        b.append("            ctx.check_hostname = False\n");
        b.append("            ctx.verify_mode = ssl.CERT_NONE\n");
        b.append("            req = urllib.request.Request(url, headers={\"User-Agent\": self.UA})\n");
        b.append("            with urllib.request.urlopen(req, timeout=15, context=ctx) as resp:\n");
        b.append("                data = resp.read()\n");
        b.append("                for enc in [\"utf-8\", \"gbk\", \"gb2312\", \"latin-1\"]:\n");
        b.append("                    try:\n");
        b.append("                        return data.decode(enc)\n");
        b.append("                    except Exception:\n");
        b.append("                        continue\n");
        b.append("                return data.decode(\"utf-8\", errors=\"replace\")\n");
        b.append("        except Exception:\n");
        b.append("            return \"\"\n\n");
        b.append("    def clean(self, text):\n");
        b.append("        if not text:\n");
        b.append("            return \"\"\n");
        b.append("        text = html_mod.unescape(str(text))\n");
        b.append("        return re.sub(r\"\\s+\", \" \", text).strip()\n\n");
        b.append("    def attr_val(self, tag_html, attr):\n");
        b.append("        m = re.search(attr + r'\\s*=\\s*[\"\\']([^\"\\']*)[\"\\']', tag_html)\n");
        b.append("        return m.group(1) if m else \"\"\n\n");
        b.append("    def parseList(self, html):\n");
        b.append("        videos = []\n");
        b.append("        seen = set()\n");
        b.append("        for item in re.finditer(r'<a[^>]+href=[\"\\']([^\"\\']+)[\"\\'][^>]*>(.*?)</a>', html, re.S):\n");
        b.append("            href, inner = item.group(1), item.group(2)\n");
        b.append("            vid = re.search(r'(?:detail|vodshow/id|vod)/?(\\d+)\\.html', href)\n");
        b.append("            if not vid or vid.group(1) in seen:\n");
        b.append("                continue\n");
        b.append("            name = self.attr_val(item.group(0), \"title\")\n");
        b.append("            if not name:\n");
        b.append("                name = self.clean(re.sub(r'<[^>]+>', '', inner))\n");
        b.append("            if not name or len(name) > 60:\n");
        b.append("                continue\n");
        b.append("            pic = re.search(r'(?:data-original|data-src|src)\\s*=\\s*[\"\\']([^\"\\']+)[\"\\']', inner)\n");
        b.append("            remark = re.search(r'class=\"[^\"]*(?:pic-text|remarks)[^\"]*\"[^>]*>([^<]+)<', inner)\n");
        b.append("            seen.add(vid.group(1))\n");
        b.append("            videos.append({\n");
        b.append("                \"vod_id\": vid.group(1),\n");
        b.append("                \"vod_name\": name,\n");
        b.append("                \"vod_pic\": pic.group(1) if pic else \"\",\n");
        b.append("                \"vod_remarks\": self.clean(remark.group(1)) if remark else \"\",\n");
        b.append("            })\n");
        b.append("        return videos\n\n");
        b.append("    def homeContent(self, filter):\n");
        b.append("        return {\"class\": self.CATEGORIES, \"filters\": {}}\n\n");
        b.append("    def homeVideoContent(self):\n");
        b.append("        html = self.getHtml(self.BASE_URL + \"/\")\n");
        b.append("        return {\"list\": self.parseList(html)[:30]}\n\n");
        b.append("    def categoryContent(self, tid, pg, filter, extend):\n");
        b.append("        page = int(pg) if str(pg).isdigit() and int(pg) > 0 else 1\n");
        b.append("        url = \"%s/vodshow/%s--------%d---.html\" % (self.BASE_URL, tid, page)\n");
        b.append("        html = self.getHtml(url)\n");
        b.append("        videos = self.parseList(html)\n");
        b.append("        pagecount = \"1\"\n");
        b.append("        pm = re.search(r'(\\d+)/(\\d+)</a>', html)\n");
        b.append("        if pm:\n");
        b.append("            pagecount = pm.group(2)\n");
        b.append("        return {\"list\": videos, \"page\": str(page), \"pagecount\": pagecount, \"limit\": 30, \"total\": str(int(pagecount) * 30)}\n\n");
        b.append("    def detailContent(self, ids):\n");
        b.append("        vid = ids[0] if isinstance(ids, list) and ids else ids\n");
        b.append("        url = \"%s/vod/%s.html\" % (self.BASE_URL, vid)\n");
        b.append("        html = self.getHtml(url)\n");
        b.append("        if not html:\n");
        b.append("            return {\"list\": []}\n");
        b.append("        vod = {\"vod_id\": str(vid)}\n");
        b.append("        hm = re.search(r'<h1[^>]*>([^<]+)</h1>', html)\n");
        b.append("        vod[\"vod_name\"] = self.clean(hm.group(1)) if hm else \"\"\n");
        b.append("        pm = re.search(r'(?:data-original|data-src|content)\\s*=\\s*[\"\\']([^\"\\']+\\.(?:jpg|jpeg|png|webp)[^\"\\']*)[\"\\']', html, re.I)\n");
        b.append("        vod[\"vod_pic\"] = pm.group(1) if pm else \"\"\n");
        b.append("        om = re.search(r'<meta[^>]+property=\"og:description\"[^>]+content=[\"\\']([^\"\\']*)[\"\\']', html)\n");
        b.append("        vod[\"vod_content\"] = self.clean(om.group(1)) if om else \"\"\n");
        b.append("        vod[\"vod_remarks\"] = \"\"\n");
        b.append("        vod[\"vod_year\"] = \"\"\n");
        b.append("        vod[\"vod_area\"] = \"\"\n");
        b.append("        vod[\"vod_actor\"] = \"\"\n");
        b.append("        vod[\"vod_director\"] = \"\"\n");
        b.append("        vod[\"vod_class\"] = \"\"\n");
        b.append("        sources, plays = [], []\n");
        b.append("        panes = re.findall(r'<div[^>]*class=\"[^\"]*module-play-list[^\"]*\"[^>]*>(.*?)</div>', html, re.S)\n");
        b.append("        tabs = re.findall(r'<div[^>]*class=\"[^\"]*module-tab-items-box[^\"]*\"[^>]*>(.*?)</div>', html, re.S)\n");
        b.append("        names = re.findall(r'<span[^>]*>([^<]+)</span>', tabs[0]) if tabs else []\n");
        b.append("        for i, pane in enumerate(panes):\n");
        b.append("            episodes = []\n");
        b.append("            for am in re.finditer(r'<a[^>]*href=[\"\\']([^\"\\']+)[\"\\'][^>]*>(.*?)</a>', pane, re.S):\n");
        b.append("                ep_name = self.clean(re.sub(r'<[^>]+>', '', am.group(2)))\n");
        b.append("                ep_href = am.group(1)\n");
        b.append("                if not ep_name or not ep_href:\n");
        b.append("                    continue\n");
        b.append("                if ep_href.startswith(\"/\"):\n");
        b.append("                    ep_href = self.BASE_URL + ep_href\n");
        b.append("                episodes.append(\"%s$%s\" % (ep_name, ep_href))\n");
        b.append("            if episodes:\n");
        b.append("                sources.append(names[i] if i < len(names) else \"线路%d\" % (i + 1))\n");
        b.append("                plays.append(\"#\".join(episodes))\n");
        b.append("        if not plays:\n");
        b.append("            episodes = []\n");
        b.append("            for am in re.finditer(r'<a[^>]*href=[\"\\']([^\"\\']*(?:play|vid)[^\"\\']*)[\"\\'][^>]*>([^<]{1,20})</a>', html):\n");
        b.append("                ep_href, ep_name = am.group(1), self.clean(am.group(2))\n");
        b.append("                if not ep_name or ep_href.startswith(\"javascript\"):\n");
        b.append("                    continue\n");
        b.append("                if ep_href.startswith(\"/\"):\n");
        b.append("                    ep_href = self.BASE_URL + ep_href\n");
        b.append("                episodes.append(\"%s$%s\" % (ep_name, ep_href))\n");
        b.append("            if episodes:\n");
        b.append("                sources.append(\"在线播放\")\n");
        b.append("                plays.append(\"#\".join(episodes))\n");
        b.append("        if sources:\n");
        b.append("            vod[\"vod_play_from\"] = \"$$$\".join(sources)\n");
        b.append("            vod[\"vod_play_url\"] = \"$$$\".join(plays)\n");
        b.append("        return {\"list\": [vod]}\n\n");
        b.append("    def searchContent(self, key, quick, pg=\"1\"):\n");
        b.append("        url = \"%s/vodsearch/-------------.html?wd=%s\" % (self.BASE_URL, urllib.parse.quote(key))\n");
        b.append("        html = self.getHtml(url)\n");
        b.append("        return {\"list\": self.parseList(html), \"page\": str(pg), \"pagecount\": \"1\", \"limit\": 30, \"total\": \"0\"}\n\n");
        b.append("    def playerContent(self, flag, id, vipFlags):\n");
        b.append("        return {\"url\": id, \"parse\": \"1\", \"header\": \"\", \"playUrl\": \"\", \"subtitle\": \"\"}\n");
        return b.toString();
    }

    // ===================== js (QuickJS 爬虫) =====================

    private static String buildJs(String url, String origin, String name, Map<String, String> categories) {
        StringBuilder b = new StringBuilder();
        b.append("/**\n");
        b.append(" * ").append(name).append(" TVBox JS 爬虫 (自动生成)\n");
        b.append(" * 站点地址: ").append(url).append("\n");
        b.append(" */\n");
        b.append("const HOST = \"").append(origin).append("\";\n");
        b.append("const NAME = \"").append(escapeJs(name)).append("\";\n");
        b.append("const UA = \"").append(UA).append("\";\n\n");
        b.append("const CLASSES = ").append(categoriesPy(categories)).append(";\n\n");
        b.append("async function get(url) {\n");
        b.append("  try {\n");
        b.append("    const res = await req(url, { headers: { 'User-Agent': UA } });\n");
        b.append("    return (res && res.content) || '';\n");
        b.append("  } catch (e) {\n");
        b.append("    return '';\n");
        b.append("  }\n");
        b.append("}\n\n");
        b.append("const clean = s => (s || '').replace(/\\s+/g, ' ').trim();\n");
        b.append("const attr = (tag, name) => { const m = tag.match(new RegExp(name + '\\\\s*=\\\\s*[\"\\\\']([^\"\\\\']*)[\"\\\\']')); return m ? m[1] : ''; };\n\n");
        b.append("function parseList(html) {\n");
        b.append("  const videos = [];\n");
        b.append("  const seen = new Set();\n");
        b.append("  const re = /<a[^>]+href=[\"']([^\"']+)[\"'][^>]*>([\\s\\S]*?)<\\/a>/g;\n");
        b.append("  let m;\n");
        b.append("  while ((m = re.exec(html)) !== null) {\n");
        b.append("    const href = m[1];\n");
        b.append("    const vid = href.match(/(?:detail|vodshow\\/id|vod)\\/?(\\d+)\\.html/);\n");
        b.append("    if (!vid || seen.has(vid[1])) continue;\n");
        b.append("    let name = attr(m[0], 'title');\n");
        b.append("    if (!name) name = clean(m[2].replace(/<[^>]+>/g, ''));\n");
        b.append("    if (!name || name.length > 60) continue;\n");
        b.append("    const pic = m[2].match(/(?:data-original|data-src|src)\\s*=\\s*[\"']([^\"']+)[\"']/);\n");
        b.append("    const remark = m[2].match(/class=\"[^\"]*(?:pic-text|remarks)[^\"]*\"[^>]*>([^<]+)</);\n");
        b.append("    seen.add(vid[1]);\n");
        b.append("    videos.push({ vod_id: vid[1], vod_name: name, vod_pic: pic ? pic[1] : '', vod_remarks: remark ? clean(remark[1]) : '' });\n");
        b.append("  }\n");
        b.append("  return videos;\n");
        b.append("}\n\n");
        b.append("async function init() {\n");
        b.append("  return true;\n");
        b.append("}\n\n");
        b.append("async function home() {\n");
        b.append("  return JSON.stringify({ class: CLASSES, filters: {} });\n");
        b.append("}\n\n");
        b.append("async function homeVod() {\n");
        b.append("  const html = await get(HOST + '/');\n");
        b.append("  return JSON.stringify({ list: parseList(html).slice(0, 30) });\n");
        b.append("}\n\n");
        b.append("async function category(tid, pg) {\n");
        b.append("  const page = (+pg > 0 ? +pg : 1);\n");
        b.append("  const html = await get(`${HOST}/vodshow/${tid}--------${page}---.html`);\n");
        b.append("  const pm = html.match(/(\\d+)\\/(\\d+)<\\/a>/);\n");
        b.append("  const pagecount = pm ? +pm[2] : 1;\n");
        b.append("  return JSON.stringify({ list: parseList(html), page, pagecount, limit: 30, total: pagecount * 30 });\n");
        b.append("}\n\n");
        b.append("async function detail(id) {\n");
        b.append("  const html = await get(`${HOST}/vod/${id}.html`);\n");
        b.append("  if (!html) return JSON.stringify({ list: [] });\n");
        b.append("  const vod = { vod_id: id };\n");
        b.append("  const hm = html.match(/<h1[^>]*>([^<]+)<\\/h1>/);\n");
        b.append("  vod.vod_name = hm ? clean(hm[1]) : '';\n");
        b.append("  const pm = html.match(/(?:data-original|data-src|content)\\s*=\\s*[\"']([^\"']+\\.(?:jpg|jpeg|png|webp)[^\"']*)[\"']/i);\n");
        b.append("  vod.vod_pic = pm ? pm[1] : '';\n");
        b.append("  const om = html.match(/<meta[^>]+property=\"og:description\"[^>]+content=[\"']([^\"']*)[\"']/);\n");
        b.append("  vod.vod_content = om ? clean(om[1]) : '';\n");
        b.append("  vod.vod_remarks = '';\n");
        b.append("  const sources = [];\n");
        b.append("  const plays = [];\n");
        b.append("  const panes = html.match(/<div[^>]*class=\"[^\"]*module-play-list[^\"]*\"[^>]*>[\\s\\S]*?<\\/div>/g) || [];\n");
        b.append("  const tabs = html.match(/<div[^>]*class=\"[^\"]*module-tab-items-box[^\"]*\"[^>]*>[\\s\\S]*?<\\/div>/g) || [];\n");
        b.append("  const names = tabs.length ? (tabs[0].match(/<span[^>]*>([^<]+)<\\/span>/g) || []).map(s => clean(s.replace(/<[^>]+>/g, ''))) : [];\n");
        b.append("  panes.forEach((pane, i) => {\n");
        b.append("    const episodes = [];\n");
        b.append("    const re = /<a[^>]*href=[\"']([^\"']+)[\"'][^>]*>([\\s\\S]*?)<\\/a>/g;\n");
        b.append("    let m;\n");
        b.append("    while ((m = re.exec(pane)) !== null) {\n");
        b.append("      const epName = clean(m[2].replace(/<[^>]+>/g, ''));\n");
        b.append("      let epHref = m[1];\n");
        b.append("      if (!epName || !epHref) continue;\n");
        b.append("      if (epHref.startsWith('/')) epHref = HOST + epHref;\n");
        b.append("      episodes.push(`${epName}$${epHref}`);\n");
        b.append("    }\n");
        b.append("    if (episodes.length) {\n");
        b.append("      sources.push(i < names.length ? names[i] : `线路${i + 1}`);\n");
        b.append("      plays.push(episodes.join('#'));\n");
        b.append("    }\n");
        b.append("  });\n");
        b.append("  if (!plays.length) {\n");
        b.append("    const episodes = [];\n");
        b.append("    const re = /<a[^>]*href=[\"']([^\"']*(?:play|vid)[^\"']*)[\"'][^>]*>([^<]{1,20})<\\/a>/g;\n");
        b.append("    let m;\n");
        b.append("    while ((m = re.exec(html)) !== null) {\n");
        b.append("      let epHref = m[1];\n");
        b.append("      const epName = clean(m[2]);\n");
        b.append("      if (!epName || epHref.startsWith('javascript')) continue;\n");
        b.append("      if (epHref.startsWith('/')) epHref = HOST + epHref;\n");
        b.append("      episodes.push(`${epName}$${epHref}`);\n");
        b.append("    }\n");
        b.append("    if (episodes.length) {\n");
        b.append("      sources.push('在线播放');\n");
        b.append("      plays.push(episodes.join('#'));\n");
        b.append("    }\n");
        b.append("  }\n");
        b.append("  if (sources.length) {\n");
        b.append("    vod.vod_play_from = sources.join('$$$');\n");
        b.append("    vod.vod_play_url = plays.join('$$$');\n");
        b.append("  }\n");
        b.append("  return JSON.stringify({ list: [vod] });\n");
        b.append("}\n\n");
        b.append("async function play(_, id) {\n");
        b.append("  return JSON.stringify({ parse: 1, url: id, header: { 'User-Agent': UA } });\n");
        b.append("}\n\n");
        b.append("async function search(wd, _, pg = '1') {\n");
        b.append("  const html = await get(`${HOST}/vodsearch/-------------.html?wd=${encodeURIComponent(wd)}`);\n");
        b.append("  return JSON.stringify({ list: parseList(html), page: +pg });\n");
        b.append("}\n\n");
        b.append("export function __jsEvalReturn() {\n");
        b.append("  return { init, home, homeVod, category, detail, play, proxy: null, search };\n");
        b.append("}\n");
        return b.toString();
    }
}
