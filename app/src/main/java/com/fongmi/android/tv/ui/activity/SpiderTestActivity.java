package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.databinding.ActivitySpiderTestBinding;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.setting.CustomSiteSetting;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.SpiderCheck;
import com.fongmi.android.tv.utils.Task;

public class SpiderTestActivity extends BaseActivity {

    private ActivitySpiderTestBinding mBinding;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SpiderTestActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySpiderTestBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        Server.get().start();
        mBinding.keyword.setText("我");
        mBinding.back.requestFocus();
    }

    @Override
    protected void initEvent() {
        mBinding.back.setOnClickListener(v -> finish());
        mBinding.choose.setOnClickListener(v -> onChoose());
        mBinding.test.setOnClickListener(v -> onTest());
    }

    private void onChoose() {
        PermissionUtil.requestFile(this, allGranted -> FileChooser.from(launcher).show());
    }

    private void onTest() {
        String script = mBinding.script.getText().toString().trim();
        if (TextUtils.isEmpty(script)) {
            showStatus(getString(R.string.spider_test_empty));
            return;
        }
        String name = mBinding.name.getText().toString().trim();
        String ext = mBinding.ext.getText().toString().trim();
        String keyword = mBinding.keyword.getText().toString().trim();
        mBinding.test.setEnabled(false);
        showStatus(getString(R.string.spider_test_running));
        Task.execute(() -> {
            SpiderCheck.CheckResult result = SpiderCheck.check(script, name, ext, keyword);
            if (result.isSuccess()) for (Site site : result.getSites()) {
                CustomSiteSetting.add(site);
                VodConfig.get().addSite(site);
            }
            App.post(() -> showResult(result));
        });
    }

    private void showResult(SpiderCheck.CheckResult result) {
        mBinding.test.setEnabled(true);
        StringBuilder builder = new StringBuilder(result.getMessage());
        if (result.isSuccess()) {
            builder.append("\n");
            for (Site site : result.getSites()) builder.append("· ").append(site.getName()).append("\n");
            builder.append(getString(R.string.spider_test_added));
        }
        showStatus(builder.toString().trim());
    }

    private void showStatus(String text) {
        mBinding.status.setText(text);
        Notify.show(text);
    }

    private final ActivityResultLauncher<Intent> launcher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
        String path = FileChooser.getPathFromUri(result.getData().getData());
        if (TextUtils.isEmpty(path)) return;
        mBinding.script.setText(path);
    });
}