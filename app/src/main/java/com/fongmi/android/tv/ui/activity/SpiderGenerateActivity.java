package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;

import androidx.appcompat.app.AlertDialog;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.databinding.ActivitySpiderGenerateBinding;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.setting.CustomSiteSetting;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.SpiderCheck;
import com.fongmi.android.tv.utils.SpiderGenerate;
import com.fongmi.android.tv.utils.Task;
import com.github.catvod.utils.Path;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.nio.charset.StandardCharsets;

public class SpiderGenerateActivity extends BaseActivity {

    private ActivitySpiderGenerateBinding mBinding;
    private SpiderGenerate.GenerateResult mResult;
    private AlertDialog mVerifyDialog;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SpiderGenerateActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySpiderGenerateBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        Server.get().start();
        mBinding.back.requestFocus();
    }

    @Override
    protected void initEvent() {
        mBinding.back.setOnClickListener(v -> finish());
        mBinding.generate.setOnClickListener(v -> onGenerate());
        mBinding.save.setOnClickListener(v -> onSave());
    }

    private String getFormat() {
        int id = mBinding.format.getCheckedRadioButtonId();
        if (id == R.id.fmtJs) return SpiderGenerate.FORMAT_JS;
        if (id == R.id.fmtJson) return SpiderGenerate.FORMAT_JSON;
        return SpiderGenerate.FORMAT_PY;
    }

    private void onGenerate() {
        String url = mBinding.url.getText().toString().trim();
        if (TextUtils.isEmpty(url)) {
            showStatus(getString(R.string.spider_generate_empty));
            return;
        }
        String name = mBinding.name.getText().toString().trim();
        String format = getFormat();
        mResult = null;
        mBinding.generate.setEnabled(false);
        mBinding.save.setEnabled(false);
        showStatus(getString(R.string.spider_generate_running));
        Task.execute(() -> {
            SpiderGenerate.GenerateResult result = SpiderGenerate.generate(url, format);
            App.post(() -> showGenerate(result, name));
        });
    }

    private void showGenerate(SpiderGenerate.GenerateResult result, String name) {
        mBinding.generate.setEnabled(true);
        if (result.isNeedVerify()) {
            showStatus(getString(R.string.spider_generate_verify));
            showVerifyDialog();
            return;
        }
        if (!result.isSuccess()) {
            String message = "fetch".equals(result.getMessage()) ? getString(R.string.spider_generate_fetch)
                    : getString(R.string.spider_generate_failed) + " " + result.getMessage();
            showStatus(message);
            return;
        }
        mResult = result;
        if (TextUtils.isEmpty(name)) mBinding.name.setText(result.getName());
        mBinding.preview.setText(result.getScript());
        mBinding.save.setEnabled(true);
        showStatus(getString(R.string.spider_generate_done));
    }

    private void showVerifyDialog() {
        if (mVerifyDialog != null && mVerifyDialog.isShowing()) return;
        mVerifyDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.spider_generate_verify_title)
                .setMessage(R.string.spider_generate_verify)
                .setPositiveButton(R.string.dialog_positive, null)
                .create();
        mVerifyDialog.show();
    }

    private void onSave() {
        if (mResult == null || !mResult.isSuccess()) {
            showStatus(getString(R.string.spider_generate_empty));
            return;
        }
        String name = mBinding.name.getText().toString().trim();
        if (TextUtils.isEmpty(name)) name = mResult.getName();
        final String siteName = name;
        String script = mBinding.preview.getText().toString();
        if (TextUtils.isEmpty(script)) {
            showStatus(getString(R.string.spider_generate_empty));
            return;
        }
        String format = mResult.getFormat();
        mBinding.save.setEnabled(false);
        showStatus(getString(R.string.spider_generate_saving));
        Task.execute(() -> {
            String message = save(siteName, script, format);
            App.post(() -> {
                mBinding.save.setEnabled(true);
                showStatus(message);
            });
        });
    }

    private String save(String name, String script, String format) {
        try {
            File file = new File(Path.tv(), safeName(name) + "." + format);
            Path.write(file, script.getBytes(StandardCharsets.UTF_8));
            String path = file.getAbsolutePath();
            if (SpiderGenerate.FORMAT_JSON.equals(format)) {
                return getString(R.string.spider_generate_saved) + "\n" + path;
            }
            SpiderCheck.CheckResult result = SpiderCheck.check(path, name, "", "");
            if (result.isSuccess()) {
                for (Site site : result.getSites()) {
                    CustomSiteSetting.add(site);
                    VodConfig.get().addSite(site);
                }
                StringBuilder builder = new StringBuilder(getString(R.string.spider_generate_saved));
                builder.append("\n").append(path).append("\n");
                for (Site site : result.getSites()) builder.append("· ").append(site.getName()).append("\n");
                builder.append(getString(R.string.spider_test_added));
                return builder.toString().trim();
            }
            return getString(R.string.spider_generate_saved) + "\n" + path + "\n" + result.getMessage();
        } catch (Throwable e) {
            return getString(R.string.spider_generate_failed) + " " + (TextUtils.isEmpty(e.getMessage()) ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private String safeName(String name) {
        String value = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\s]+", "_").trim();
        return TextUtils.isEmpty(value) ? "spider" : value;
    }

    private void showStatus(String text) {
        mBinding.status.setText(text);
        Notify.show(text);
    }
}
