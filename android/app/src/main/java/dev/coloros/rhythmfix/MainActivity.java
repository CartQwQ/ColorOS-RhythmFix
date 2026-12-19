package dev.coloros.rhythmfix;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

/**
 * ColorOS 四指触控修复主界面。
 * 作者：CarKuno (GitHub @CartQwQ)
 */
public class MainActivity extends Activity {

    private static final int REQ_SHIZUKU_CODE = 1001;
    private static final String VERIFY_CMD = "adb shell \"logcat -d | grep OplusGestureObserver | tail -n 10\"";

    private enum Mode {
        NONE, SHIZUKU, ROOT
    }

    private View viewStatusDot;
    private TextView tvStatusTitle;
    private TextView tvModeChip;
    private TextView tvStatusDesc;
    private TextView tvSummary;
    private TextView tvProgressPct;
    private TextView tvEmpty;
    private TextView tvFooter;
    private ProgressBar progressFixed;
    private EditText etSearch;
    private Button btnAuth;
    private Button btnFixAll;
    private Button btnRefresh;
    private Button btnAddPkg;
    private Button btnRestoreAll;
    private ImageButton btnAbout;
    private ListView listGames;

    private final List<GameFixRepository.GameEntry> allGames = new ArrayList<>();
    private final List<GameFixRepository.GameEntry> visibleGames = new ArrayList<>();
    private String searchQuery = "";
    private GameAdapter adapter;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private volatile Mode mode = Mode.NONE;
    private volatile IShellService shellService;
    private boolean userServiceBound = false;
    private boolean busy = false;

    private final Shizuku.UserServiceArgs serviceArgs = new Shizuku.UserServiceArgs(
            new ComponentName(BuildConfig.APPLICATION_ID, ShellService.class.getName())
    )
            .daemon(false)
            .processNameSuffix("shell_service")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE);

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            if (service != null && service.pingBinder()) {
                shellService = IShellService.Stub.asInterface(service);
                mode = Mode.SHIZUKU;
                runOnUiThread(() -> {
                    updateStatusUi(
                            R.drawable.dot_ok,
                            "Shizuku 已连接",
                            "免 Root",
                            getColor(R.color.ok),
                            getColor(R.color.ok_soft),
                            "已自动跟随游戏助手与系统游戏列表。",
                            false,
                            null
                    );
                    refreshGames();
                });
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            shellService = null;
            if (mode == Mode.SHIZUKU) {
                mode = Mode.NONE;
            }
            runOnUiThread(MainActivity.this::detectEnvironment);
        }
    };

    private final Shizuku.OnBinderReceivedListener binderReceivedListener = () ->
            runOnUiThread(this::detectEnvironment);

    private final Shizuku.OnBinderDeadListener binderDeadListener = () -> {
        shellService = null;
        userServiceBound = false;
        if (mode == Mode.SHIZUKU) {
            mode = Mode.NONE;
        }
        runOnUiThread(this::detectEnvironment);
    };

    private final Shizuku.OnRequestPermissionResultListener permissionResultListener =
            (requestCode, grantResult) -> {
                if (requestCode == REQ_SHIZUKU_CODE) {
                    if (grantResult == PackageManager.PERMISSION_GRANTED) {
                        bindShizukuService();
                    } else {
                        updateStatusUi(
                                R.drawable.dot_warn,
                                "Shizuku 未授权",
                                "未授权",
                                getColor(R.color.warn),
                                getColor(R.color.warn_soft),
                                "请点击「授权」允许通过 Shizuku 修改防误触键。",
                                true,
                                "授权"
                        );
                    }
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        viewStatusDot = findViewById(R.id.view_status_dot);
        tvStatusTitle = findViewById(R.id.tv_status_title);
        tvModeChip = findViewById(R.id.tv_mode_chip);
        tvStatusDesc = findViewById(R.id.tv_status_desc);
        tvSummary = findViewById(R.id.tv_summary);
        tvProgressPct = findViewById(R.id.tv_progress_pct);
        tvEmpty = findViewById(R.id.tv_empty);
        tvFooter = findViewById(R.id.tv_footer);
        progressFixed = findViewById(R.id.progress_fixed);
        etSearch = findViewById(R.id.et_search);
        btnAuth = findViewById(R.id.btn_auth);
        btnFixAll = findViewById(R.id.btn_fix_all);
        btnRefresh = findViewById(R.id.btn_refresh);
        btnAddPkg = findViewById(R.id.btn_add_pkg);
        btnRestoreAll = findViewById(R.id.btn_restore_all);
        btnAbout = findViewById(R.id.btn_about);
        listGames = findViewById(R.id.list_games);

        tvFooter.setText("By " + getString(R.string.author_name) + " (@" + getString(R.string.author_github)
                + ") · v" + BuildConfig.VERSION_NAME + " · 桌面三指截屏不受影响");

        adapter = new GameAdapter();
        listGames.setAdapter(adapter);

        btnAuth.setOnClickListener(v -> onAuthButtonClick());
        btnAbout.setOnClickListener(v -> showAboutDialog());
        tvFooter.setOnClickListener(v -> showAboutDialog());
        btnFixAll.setOnClickListener(v -> applyAll(true));
        btnRestoreAll.setOnClickListener(v -> confirmRestoreAll());
        btnRefresh.setOnClickListener(v -> {
            if (mode == Mode.NONE) {
                detectEnvironment();
            } else {
                refreshGames();
            }
        });
        btnAddPkg.setOnClickListener(v -> showAppPickerDialog());

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                applyFilter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener);
        Shizuku.addBinderDeadListener(binderDeadListener);
        Shizuku.addRequestPermissionResultListener(permissionResultListener);

        detectEnvironment();
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceivedListener);
        Shizuku.removeBinderDeadListener(binderDeadListener);
        Shizuku.removeRequestPermissionResultListener(permissionResultListener);
        if (userServiceBound) {
            try {
                Shizuku.unbindUserService(serviceArgs, serviceConnection, true);
            } catch (Throwable ignored) {
            }
        }
        executor.shutdownNow();
        super.onDestroy();
    }

    private void onAuthButtonClick() {
        if (isShizukuRunning()) {
            try {
                if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                    bindShizukuService();
                } else {
                    Shizuku.requestPermission(REQ_SHIZUKU_CODE);
                }
            } catch (Throwable t) {
                toast("请求 Shizuku 授权失败: " + t.getMessage());
            }
        } else {
            detectEnvironment();
        }
    }

    private boolean isShizukuRunning() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    private void detectEnvironment() {
        if (isShizukuRunning()) {
            try {
                if (Shizuku.isPreV11()) {
                    updateStatusUi(
                            R.drawable.dot_warn,
                            "Shizuku 版本过旧",
                            "需更新",
                            getColor(R.color.warn),
                            getColor(R.color.warn_soft),
                            "请更新 Shizuku 至 11 或更高版本。",
                            true,
                            "重试"
                    );
                    return;
                }
                if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                    if (shellService != null) {
                        mode = Mode.SHIZUKU;
                        updateStatusUi(
                                R.drawable.dot_ok,
                                "Shizuku 已连接",
                                "免 Root",
                                getColor(R.color.ok),
                                getColor(R.color.ok_soft),
                                "已自动跟随游戏助手与系统游戏列表。",
                                false,
                                null
                        );
                        refreshGames();
                    } else {
                        updateStatusUi(
                                R.drawable.dot_warn,
                                "正在连接 Shizuku…",
                                "连接中",
                                getColor(R.color.warn),
                                getColor(R.color.warn_soft),
                                "稍等片刻即可自动读取游戏列表。",
                                false,
                                null
                        );
                        bindShizukuService();
                    }
                } else {
                    updateStatusUi(
                            R.drawable.dot_warn,
                            "等待 Shizuku 授权",
                            "Shizuku",
                            getColor(R.color.warn),
                            getColor(R.color.warn_soft),
                            "点击右侧「授权」，完成后即可一键免 Root 修复。",
                            true,
                            "授权"
                    );
                    setActionsEnabled(false);
                }
            } catch (Throwable t) {
                updateStatusUi(
                        R.drawable.dot_err,
                        "Shizuku 状态异常",
                        "异常",
                        getColor(R.color.err),
                        getColor(R.color.err_soft),
                        t.getMessage(),
                        true,
                        "重试"
                );
            }
            return;
        }

        updateStatusUi(
                R.drawable.dot_warn,
                "正在检测环境…",
                "检测中",
                getColor(R.color.text_secondary),
                getColor(R.color.surface_alt),
                "未检测到运行中的 Shizuku，正在尝试 Root 兜底。",
                false,
                null
        );
        setActionsEnabled(false);
        executor.execute(() -> {
            boolean hasRoot = GameFixRepository.checkRootAvailable();
            runOnUiThread(() -> {
                if (hasRoot) {
                    mode = Mode.ROOT;
                    updateStatusUi(
                            R.drawable.dot_ok,
                            "Root 模式已就绪",
                            "Root",
                            getColor(R.color.ok),
                            getColor(R.color.ok_soft),
                            "未运行 Shizuku，已自动切换为 Root 模式。",
                            false,
                            null
                    );
                    refreshGames();
                } else {
                    mode = Mode.NONE;
                    updateStatusUi(
                            R.drawable.dot_err,
                            "未连接权限通道",
                            "未就绪",
                            getColor(R.color.err),
                            getColor(R.color.err_soft),
                            "请启动 Shizuku（无线调试即可，免电脑 / 免 Root）。",
                            true,
                            "重试"
                    );
                    tvEmpty.setVisibility(View.VISIBLE);
                    tvEmpty.setText("未检测到 Shizuku 或 Root\n\n免电脑步骤：\n1. 安装并打开 Shizuku\n2. 开发者选项开启「无线调试」并启动 Shizuku\n3. 回到本应用点击「重试」并授权");
                    setActionsEnabled(false);
                }
            });
        });
    }

    private void bindShizukuService() {
        try {
            userServiceBound = true;
            Shizuku.bindUserService(serviceArgs, serviceConnection);
        } catch (Throwable t) {
            userServiceBound = false;
            updateStatusUi(
                    R.drawable.dot_err,
                    "连接 Shizuku 失败",
                    "失败",
                    getColor(R.color.err),
                    getColor(R.color.err_soft),
                    t.getMessage(),
                    true,
                    "重试"
            );
        }
    }

    private GameFixRepository.CommandRunner currentRunner() {
        if (mode == Mode.SHIZUKU && shellService != null) {
            final IShellService svc = shellService;
            return svc::exec;
        }
        if (mode == Mode.ROOT) {
            return GameFixRepository::runAsRoot;
        }
        return null;
    }

    private void updateStatusUi(
            int dotRes,
            String title,
            String chipText,
            int chipColor,
            int chipBgColor,
            String desc,
            boolean showBtn,
            String btnText
    ) {
        viewStatusDot.setBackgroundResource(dotRes);
        tvStatusTitle.setText(title);
        tvModeChip.setText(chipText);
        tvModeChip.setTextColor(chipColor);
        tvModeChip.getBackground().mutate().setTint(chipBgColor);
        tvStatusDesc.setText(desc == null ? "" : desc);
        btnAuth.setVisibility(showBtn ? View.VISIBLE : View.GONE);
        if (btnText != null) {
            btnAuth.setText(btnText);
        }
    }

    private void setActionsEnabled(boolean enabled) {
        btnFixAll.setEnabled(enabled && !busy);
        btnRestoreAll.setEnabled(enabled && !busy);
        btnAddPkg.setEnabled(enabled && !busy);
        btnRefresh.setEnabled(!busy);
        btnFixAll.setAlpha(btnFixAll.isEnabled() ? 1.0f : 0.45f);
        btnRestoreAll.setAlpha(btnRestoreAll.isEnabled() ? 1.0f : 0.45f);
        btnAddPkg.setAlpha(btnAddPkg.isEnabled() ? 1.0f : 0.45f);
    }

    private void refreshGames() {
        GameFixRepository.CommandRunner runner = currentRunner();
        if (runner == null || busy) {
            return;
        }
        busy = true;
        setActionsEnabled(false);
        tvSummary.setText("正在扫描游戏助手与系统游戏列表…");

        executor.execute(() -> {
            try {
                List<GameFixRepository.GameEntry> loaded = GameFixRepository.loadGames(getPackageManager(), runner);
                runOnUiThread(() -> {
                    busy = false;
                    allGames.clear();
                    allGames.addAll(loaded);
                    updateSummaryProgress();
                    applyFilter();
                    setActionsEnabled(true);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    busy = false;
                    tvSummary.setText("扫描失败");
                    toast("扫描失败: " + e.getMessage());
                    setActionsEnabled(true);
                });
            }
        });
    }

    private void updateSummaryProgress() {
        int total = allGames.size();
        int fixed = 0;
        for (GameFixRepository.GameEntry e : allGames) {
            if (e.isFixed()) {
                fixed++;
            }
        }
        tvSummary.setText("共发现 " + total + " 款游戏 · 已修复 " + fixed + " 款");
        int pct = total == 0 ? 0 : (int) Math.round(fixed * 100.0 / total);
        progressFixed.setProgress(pct);
        tvProgressPct.setText(total == 0 ? "" : pct + "%");
        tvProgressPct.setTextColor(pct == 100 ? getColor(R.color.ok) : getColor(R.color.text_secondary));
    }

    private void applyFilter() {
        visibleGames.clear();
        if (searchQuery.isEmpty()) {
            visibleGames.addAll(allGames);
        } else {
            for (GameFixRepository.GameEntry e : allGames) {
                if (e.label.toLowerCase(Locale.ROOT).contains(searchQuery)
                        || e.packageName.toLowerCase(Locale.ROOT).contains(searchQuery)) {
                    visibleGames.add(e);
                }
            }
        }
        adapter.notifyDataSetChanged();
        if (allGames.isEmpty()) {
            tvEmpty.setVisibility(View.VISIBLE);
            tvEmpty.setText("暂未自动发现游戏\n\n请先在系统「游戏助手」中添加游戏，或点击「+ 手动包名」。");
        } else if (visibleGames.isEmpty()) {
            tvEmpty.setVisibility(View.VISIBLE);
            tvEmpty.setText("没有匹配 “" + searchQuery + "” 的游戏");
        } else {
            tvEmpty.setVisibility(View.GONE);
        }
    }

    private void applyOne(String pkg, boolean enable) {
        GameFixRepository.CommandRunner runner = currentRunner();
        if (runner == null || busy) {
            return;
        }
        busy = true;
        setActionsEnabled(false);
        executor.execute(() -> {
            try {
                GameFixRepository.setFixed(runner, pkg, enable);
                runOnUiThread(() -> {
                    busy = false;
                    toast(enable ? "已修复，切回桌面重进游戏生效" : "已还原四指键为 0");
                    refreshGames();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    busy = false;
                    toast("操作失败: " + e.getMessage());
                    refreshGames();
                });
            }
        });
    }

    private void applyAll(boolean enable) {
        GameFixRepository.CommandRunner runner = currentRunner();
        if (runner == null || busy || allGames.isEmpty()) {
            if (allGames.isEmpty()) {
                toast("暂无可操作的游戏，可先刷新或手动添加包名");
            }
            return;
        }
        busy = true;
        setActionsEnabled(false);
        final List<GameFixRepository.GameEntry> snapshot = new ArrayList<>(allGames);
        executor.execute(() -> {
            try {
                GameFixRepository.setAllFixed(runner, snapshot, enable);
                runOnUiThread(() -> {
                    busy = false;
                    toast(enable
                            ? "已修复全部 " + snapshot.size() + " 款游戏，切回桌面重进生效"
                            : "已还原全部 " + snapshot.size() + " 款游戏");
                    refreshGames();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    busy = false;
                    toast("批量操作失败: " + e.getMessage());
                    refreshGames();
                });
            }
        });
    }

    private void confirmRestoreAll() {
        if (allGames.isEmpty()) {
            toast("列表为空");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("全部还原")
                .setMessage("确认把这 " + allGames.size() + " 款游戏的四指防误触键改回 0 吗？")
                .setPositiveButton("还原", (d, w) -> applyAll(false))
                .setNegativeButton("取消", null)
                .show();
    }

    private void applyPackages(List<String> pkgs) {
        GameFixRepository.CommandRunner runner = currentRunner();
        if (runner == null || busy || pkgs.isEmpty()) {
            return;
        }
        busy = true;
        setActionsEnabled(false);
        executor.execute(() -> {
            try {
                GameFixRepository.setPackagesFixed(runner, pkgs, true);
                runOnUiThread(() -> {
                    busy = false;
                    toast("已添加并修复 " + pkgs.size() + " 款应用，切回桌面重进生效");
                    refreshGames();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    busy = false;
                    toast("操作失败: " + e.getMessage());
                    refreshGames();
                });
            }
        });
    }

    private void showAppPickerDialog() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_app_picker, null, false);
        EditText etPickSearch = view.findViewById(R.id.et_pick_search);
        TextView tvPickHint = view.findViewById(R.id.tv_pick_hint);
        ListView listPickApps = view.findViewById(R.id.list_pick_apps);

        final List<GameFixRepository.InstalledApp> loadedApps = new ArrayList<>();
        final List<GameFixRepository.InstalledApp> filteredApps = new ArrayList<>();
        final Set<String> selectedPkgs = new HashSet<>();

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("从已安装应用选择")
                .setView(view)
                .setPositiveButton("修复选中 (0)", null)
                .setNeutralButton("手动输入", (d, w) -> showAddPackageDialog())
                .setNegativeButton("取消", null)
                .create();

        final BaseAdapter pickAdapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return filteredApps.size();
            }

            @Override
            public GameFixRepository.InstalledApp getItem(int position) {
                return filteredApps.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                PickViewHolder holder;
                if (convertView == null) {
                    convertView = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_app_pick, parent, false);
                    holder = new PickViewHolder(convertView);
                    convertView.setTag(holder);
                } else {
                    holder = (PickViewHolder) convertView.getTag();
                }
                GameFixRepository.InstalledApp app = getItem(position);
                holder.tvLabel.setText(app.label);
                holder.tvPkg.setText(app.packageName);
                if (app.icon != null) {
                    holder.ivIcon.setImageDrawable(app.icon);
                } else {
                    holder.ivIcon.setImageResource(R.mipmap.ic_launcher);
                }
                holder.cbPick.setChecked(selectedPkgs.contains(app.packageName));
                return convertView;
            }
        };

        listPickApps.setAdapter(pickAdapter);

        Runnable updatePositiveText = () -> {
            Button posBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (posBtn != null) {
                posBtn.setText("修复选中 (" + selectedPkgs.size() + ")");
                posBtn.setEnabled(!selectedPkgs.isEmpty());
                posBtn.setAlpha(selectedPkgs.isEmpty() ? 0.5f : 1.0f);
            }
        };

        Runnable applyPickFilter = () -> {
            String q = etPickSearch.getText() == null ? "" : etPickSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
            filteredApps.clear();
            for (GameFixRepository.InstalledApp app : loadedApps) {
                if (q.isEmpty()
                        || app.label.toLowerCase(Locale.ROOT).contains(q)
                        || app.packageName.toLowerCase(Locale.ROOT).contains(q)) {
                    filteredApps.add(app);
                }
            }
            pickAdapter.notifyDataSetChanged();
            if (loadedApps.isEmpty()) {
                tvPickHint.setText("没有更多可添加的用户应用，可点击「手动输入」。");
            } else {
                tvPickHint.setText("共 " + filteredApps.size() + " 个可选应用 · 已选 " + selectedPkgs.size() + " 个");
            }
        };

        listPickApps.setOnItemClickListener((parent, itemView, position, id) -> {
            GameFixRepository.InstalledApp app = filteredApps.get(position);
            if (selectedPkgs.contains(app.packageName)) {
                selectedPkgs.remove(app.packageName);
            } else {
                selectedPkgs.add(app.packageName);
            }
            pickAdapter.notifyDataSetChanged();
            tvPickHint.setText("共 " + filteredApps.size() + " 个可选应用 · 已选 " + selectedPkgs.size() + " 个");
            updatePositiveText.run();
        });

        etPickSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                applyPickFilter.run();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        dialog.setOnShowListener(d -> {
            updatePositiveText.run();
            Button posBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (posBtn != null) {
                posBtn.setOnClickListener(v -> {
                    if (selectedPkgs.isEmpty()) {
                        return;
                    }
                    List<String> pkgs = new ArrayList<>(selectedPkgs);
                    dialog.dismiss();
                    applyPackages(pkgs);
                });
            }
        });

        dialog.show();

        final Set<String> exclude = new HashSet<>();
        exclude.add(getPackageName());
        for (GameFixRepository.GameEntry g : allGames) {
            exclude.add(g.packageName);
        }

        executor.execute(() -> {
            List<GameFixRepository.InstalledApp> apps = GameFixRepository.loadUserApps(getPackageManager(), exclude);
            runOnUiThread(() -> {
                if (!dialog.isShowing()) {
                    return;
                }
                loadedApps.clear();
                loadedApps.addAll(apps);
                applyPickFilter.run();
                updatePositiveText.run();
            });
        });
    }

    private void showAddPackageDialog() {
        EditText input = new EditText(this);
        input.setHint("例如 com.xd.arcaea.tapcn");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int pad = (int) (18 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
                .setTitle("手动修复指定包名")
                .setMessage("用于补录未被游戏助手或系统列表识别的音游/渠道服包名：")
                .setView(input)
                .setPositiveButton("立即修复", (d, w) -> {
                    String pkg = input.getText().toString().trim();
                    if (!GameFixRepository.isValidPackageName(pkg)) {
                        toast("包名格式无效");
                        return;
                    }
                    applyOne(pkg, true);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showAboutDialog() {
        String author = getString(R.string.author_name);
        String gh = getString(R.string.author_github);
        String repoUrl = getString(R.string.repo_url);
        String msg = "版本：v" + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")\n"
                + "作者：" + author + " (GitHub @" + gh + ")\n"
                + "协议：MIT License\n"
                + "仓库：" + repoUrl + "\n\n"
                + "【修复原理】\n"
                + "ColorOS 在 4 指同按时，前 3 指常触发 OplusMultiGestureThreeStrategy 抢先调用 pilferPointers，导致游戏整拍 4 押被取消。\n\n"
                + "本工具为游戏助手中的每款游戏启用隐藏防误触键，进入游戏后系统自动注销三指手势监控；切回桌面时自动恢复，日常三指截屏不受影响，重启不失效。\n\n"
                + "【验证命令】\n" + VERIFY_CMD;

        new AlertDialog.Builder(this)
                .setTitle("关于 ColorOS 四指修复")
                .setMessage(msg)
                .setPositiveButton("打开 GitHub", (d, w) -> openUrl(repoUrl))
                .setNeutralButton("复制验证命令", (d, w) -> copyText("验证命令", VERIFY_CMD))
                .setNegativeButton("关闭", null)
                .show();
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            copyText("仓库链接", url);
        }
    }

    private void copyText(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            toast("已复制" + label);
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private final class GameAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return visibleGames.size();
        }

        @Override
        public GameFixRepository.GameEntry getItem(int position) {
            return visibleGames.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                convertView = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_game, parent, false);
                holder = new ViewHolder(convertView);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            GameFixRepository.GameEntry entry = getItem(position);
            holder.tvLabel.setText(entry.label);
            holder.tvPkg.setText(entry.packageName);
            if (entry.icon != null) {
                holder.ivIcon.setImageDrawable(entry.icon);
            } else {
                holder.ivIcon.setImageResource(R.mipmap.ic_launcher);
            }

            if (entry.fromAssistant && entry.fromGameManager) {
                holder.tvSource.setText("游戏助手 · 系统游戏");
            } else if (entry.fromAssistant) {
                holder.tvSource.setText("游戏助手");
            } else if (entry.fromGameManager) {
                holder.tvSource.setText("系统游戏列表");
            } else {
                holder.tvSource.setText("手动添加");
            }

            if (entry.isFixed()) {
                holder.tvBadge.setText("已修复");
                holder.tvBadge.setBackgroundResource(R.drawable.bg_badge_ok);
                holder.tvBadge.setTextColor(getColor(R.color.ok));
            } else if (!entry.hasFourFingerKey()) {
                holder.tvBadge.setText("未配置");
                holder.tvBadge.setBackgroundResource(R.drawable.bg_badge_warn);
                holder.tvBadge.setTextColor(getColor(R.color.warn));
            } else {
                holder.tvBadge.setText("未修复");
                holder.tvBadge.setBackgroundResource(R.drawable.bg_badge_warn);
                holder.tvBadge.setTextColor(getColor(R.color.warn));
            }

            holder.swFix.setOnCheckedChangeListener(null);
            holder.swFix.setChecked(entry.isFixed());
            holder.swFix.setEnabled(!busy && mode != Mode.NONE);
            holder.swFix.setOnCheckedChangeListener((buttonView, isChecked) ->
                    applyOne(entry.packageName, isChecked));

            return convertView;
        }
    }

    private static final class PickViewHolder {
        final ImageView ivIcon;
        final TextView tvLabel;
        final TextView tvPkg;
        final CheckBox cbPick;

        PickViewHolder(View view) {
            ivIcon = view.findViewById(R.id.iv_pick_icon);
            tvLabel = view.findViewById(R.id.tv_pick_label);
            tvPkg = view.findViewById(R.id.tv_pick_pkg);
            cbPick = view.findViewById(R.id.cb_pick);
        }
    }

    private static final class ViewHolder {
        final ImageView ivIcon;
        final TextView tvLabel;
        final TextView tvBadge;
        final TextView tvPkg;
        final TextView tvSource;
        final Switch swFix;

        ViewHolder(View view) {
            ivIcon = view.findViewById(R.id.iv_icon);
            tvLabel = view.findViewById(R.id.tv_label);
            tvBadge = view.findViewById(R.id.tv_badge);
            tvPkg = view.findViewById(R.id.tv_pkg);
            tvSource = view.findViewById(R.id.tv_source);
            swFix = view.findViewById(R.id.sw_fix);
        }
    }
}
