package com.fongmi.android.tv.setting;

import android.text.TextUtils;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.utils.Prefers;
import com.github.catvod.utils.Util;
import com.google.gson.reflect.TypeToken;

import java.util.ArrayList;
import java.util.List;

public class CustomSiteSetting {

    private static final String KEY = "custom_sites";

    public static List<Site> getAll() {
        String json = Prefers.getString(KEY);
        if (TextUtils.isEmpty(json)) return new ArrayList<>();
        try {
            List<Site> items = App.gson().fromJson(json, TypeToken.getParameterized(List.class, Site.class).getType());
            return items == null ? new ArrayList<>() : items;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    public static void add(Site site) {
        if (site == null || site.isEmpty()) return;
        site.setApi(portable(site.getApi()));
        if (TextUtils.isEmpty(site.getKey())) site.setKey("custom_" + Util.md5(site.getApi() + "|" + site.getExt()));
        List<Site> items = getAll();
        items.removeIf(item -> item.getKey().equals(site.getKey()));
        items.add(site);
        Prefers.put(KEY, App.gson().toJson(items));
    }

    private static String portable(String api) {
        String base = Server.get().getAddress("/file/");
        return api.startsWith(base) ? "file://" + api.substring(base.length()) : api;
    }

    public static String resolve(String api) {
        if (TextUtils.isEmpty(api)) return "";
        return api.startsWith("file:") || api.startsWith("assets:") ? UrlUtil.convert(api) : api;
    }

    public static Site runtime(Site site) {
        Site copy = App.gson().fromJson(App.gson().toJson(site), Site.class);
        if (copy == null) return site;
        copy.setApi(resolve(copy.getApi()));
        return copy;
    }
}