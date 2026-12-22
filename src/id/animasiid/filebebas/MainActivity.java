package id.animasiid.filebebas;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.IBinder;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.os.RemoteException;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.webkit.MimeTypeMap;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Switch;
import android.text.InputType;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.HashSet;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;

import org.json.JSONObject;
import java.io.FileWriter;
import java.nio.file.Files;
import java.util.Set;

import rikka.shizuku.Shizuku;

/**
 * FileBebas — file manager Android 14 tanpa root, 3 mode akses:
 * 1) Biasa  : izin "Akses semua file" -> semua folder umum bisa baca/tulis.
 * 2) Izin Folder (SAF): pengguna memilih folder, izinnya diingat permanen.
 * 3) Shizuku: tanpa root lewat Wireless Debugging -> bisa masuk
 *    Android/data & Android/obb (folder yang dibatasi Android 11+).
 * Yang tetap tidak bisa tanpa root: /data/data milik aplikasi lain.
 */
public class MainActivity extends Activity {

    private static final int MODE_NORMAL = 0;
    private static final int MODE_SAF = 1;
    private static final int MODE_SHIZUKU = 2;
    private static final int MODE_ADB = 3;

    private static final int REQ_SAF_TREE = 2001;
    private static final int REQ_SHIZUKU_PERM = 2002;
    private static final String SDCARD = T("/storage/emulated/0");
    private static final String SHIZUKU_PKG = T("moe.shizuku.privileged.api");
    private static final int MAX_EDIT_BYTES = 512 * 1024;
    /** File sebesar ini atau lebih ditawari salin di background. */
    private static final long BIG_COPY_BYTES = 50L * 1024 * 1024;

    private static class Entry {
        String name;
        String path;   // mode biasa & shizuku
        Uri uri;       // mode SAF
        boolean isDir;
        long size;
        long modified;
        int itemCount = -1;
    }

    private int mode = MODE_NORMAL;
    private String currentPath = SDCARD;
    private Uri safTreeUri;
    private Uri safDocUri;
    private final List<Uri> safStack = new ArrayList<>();
    private final List<String> safNameStack = new ArrayList<>();

    private final List<Entry> allEntries = new ArrayList<>();
    private final List<Entry> shownEntries = new ArrayList<>();
    private ArrayAdapter<Entry> adapter;
    private ProgressBar progressBar;
    private int loadGeneration;
    private static final SimpleDateFormat DATE_FORMAT =
            new SimpleDateFormat(T("dd/MM/yyyy • hh:mm a"), Locale.US);
    private TextView pathView;
    private TextView statusView;
    private EditText searchBox;
    private Button pasteButton;
    private ScrollView homeScroll;
    private LinearLayout homeContent;
    private View pathRowView;
    private View bottomView;
    private ListView listView;
    private GridView gridView;
    private ArrayAdapter<Entry> gridAdapter;
    private ImageView viewToggleBtn;
    private boolean gridMode;
    private boolean homeVisible;
    private ScrollView settingsScroll;
    private LinearLayout settingsContent;
    private boolean settingsVisible;
    private String settingsSub;
    private boolean safeUnlocked;
    private String virtualTitle;
    private View headerView;
    private TextView headerTitle;
    private View menuRowView;
    private Button fabButton;
    private View listFrameView;
    private String pendingInstallPath;
    // Mode pilih banyak file (tekan lama)
    private boolean selectionMode;
    private final Map<String, Entry> selectedEntries = new LinkedHashMap<>();
    private View selectionBar;
    private View selectionBottomBar;
    private View copyDestBar;
    private TextView copyDestLabel;
    private boolean copyDirectMode;
    private TextView selectionInfo;
    private TextView selectAllCheck;
    // Clipboard banyak file
    private final List<String> clipPaths = new ArrayList<>();
    private final List<String> clipNames = new ArrayList<>();
    private final List<Boolean> clipDirs = new ArrayList<>();
    private final List<Long> clipSizes = new ArrayList<>();
    private final List<Uri> clipSafUris = new ArrayList<>();
    // Thumbnail
    private final android.util.LruCache<String, Bitmap> thumbCache =
            new android.util.LruCache<String, Bitmap>(8 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };
    private final Map<String, android.graphics.drawable.Drawable> apkIconCache =
            new java.util.HashMap<>();
    private final java.util.concurrent.ExecutorService thumbExecutor =
            java.util.concurrent.Executors.newFixedThreadPool(3);

    // Clipboard salin/potong
    private String clipPath;
    private Uri clipSafUri;
    private String clipName;
    private boolean clipIsDir;
    private boolean clipCut;
    private int clipMode = -1;

    private IFileService fileService;
    private boolean shizukuBound;
    private String pendingShizukuPath;
    private boolean pendingAllFilesCheck;

    private final Shizuku.OnRequestPermissionResultListener permListener =
            (requestCode, grantResult) -> {
                if (requestCode != REQ_SHIZUKU_PERM) return;
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    bindShizukuService();
                } else {
                    toast(T("Izin Shizuku ditolak. Tekan tombol Shizuku lalu pilih Izinkan."));
                }
            };

    private final Shizuku.OnBinderReceivedListener binderReceivedListener =
            () -> runOnUiThread(this::updateStatus);
    private final Shizuku.OnBinderDeadListener binderDeadListener = () -> {
        fileService = null;
        shizukuBound = false;
        runOnUiThread(this::updateStatus);
    };

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            fileService = IFileService.Stub.asInterface(binder);
            shizukuBound = true;
            mode = MODE_SHIZUKU;
            String target = pendingShizukuPath != null
                    ? pendingShizukuPath : SDCARD + T("/Android/data");
            pendingShizukuPath = null;
            currentPath = target;
            toast(T("Mode Shizuku aktif (tanpa root)."));
            loadCurrent();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            fileService = null;
            shizukuBound = false;
            updateStatus();
        }
    };

    private Shizuku.UserServiceArgs shizukuArgs() {
        return new Shizuku.UserServiceArgs(
                new ComponentName(getPackageName(), FileService.class.getName()))
                .daemon(false)
                .processNameSuffix(T("filebebas"))
                .tag(T("filebebas"))
                .version(1);
    }

    // ------------------------------------------------------------------ UI

    /** Terjemahkan teks UI ke bahasa aktif (Indonesia/English). */
    private static String T(String id) {
        return Lang.T(id);
    }

    private final android.content.BroadcastReceiver copyDoneReceiver =
            new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    boolean ok = intent.getBooleanExtra(T("ok"), false);
                    boolean wasCancelled = intent.getBooleanExtra(T("cancelled"), false);
                    String label = intent.getStringExtra(T("label"));
                    toast(wasCancelled ? T("Penyalinan dibatalkan")
                            : ok ? T("Penyalinan selesai: ") + label
                            : T("Penyalinan gagal: ") + label);
                    if (settingsVisible) { /* halaman Pengaturan tidak berubah */ }
                    else if (homeVisible) showHome();
                    else refreshCurrent();
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Lang.load(this);
        buildUi();
        android.content.IntentFilter copyFilter =
                new android.content.IntentFilter(CopyService.ACTION_DONE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(copyDoneReceiver, copyFilter, RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(copyDoneReceiver, copyFilter);
        }
        maybeAutoCheckUpdate();
        try {
            Shizuku.addRequestPermissionResultListener(permListener);
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener);
            Shizuku.addBinderDeadListener(binderDeadListener);
        } catch (Throwable ignored) {
        }
        if (Build.VERSION.SDK_INT < 33
                && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
        }
        if (getIntent() != null && getIntent().getBooleanExtra(T("adb_connected"), false)) {
            mode = MODE_ADB;
            currentPath = SDCARD + T("/Android/data");
            loadCurrent();
        } else {
            showHome();
        }
        SharedPreferences prefs = getSharedPreferences(T("filebebas"), MODE_PRIVATE);
        if (!prefs.getBoolean(T("intro_seen"), false)) {
            prefs.edit().putBoolean(T("intro_seen"), true).apply();
            showIntro();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra(T("adb_connected"), false)) {
            mode = MODE_ADB;
            currentPath = SDCARD + T("/Android/data");
            loadCurrent();
        }
    }

    @Override
    public void onBackPressed() {
        if (selectionMode) {
            exitSelection();
        } else if (settingsVisible) {
            if (settingsSub != null) showSettings();
            else showHome();
        } else if (homeVisible) {
            super.onBackPressed();
        } else {
            goUp();
        }
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(copyDoneReceiver);
        } catch (Throwable ignored) {
        }
        try {
            Shizuku.removeRequestPermissionResultListener(permListener);
            Shizuku.removeBinderReceivedListener(binderReceivedListener);
            Shizuku.removeBinderDeadListener(binderDeadListener);
            if (shizukuBound) Shizuku.unbindUserService(shizukuArgs(), serviceConnection, true);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatus();
        if (pendingInstallPath != null && Build.VERSION.SDK_INT >= 26
                && getPackageManager().canRequestPackageInstalls()) {
            String path = pendingInstallPath;
            pendingInstallPath = null;
            launchView(SimpleProvider.uriFor(new File(path)),
                    T("application/vnd.android.package-archive"));
        }
        if (pendingAllFilesCheck) {
            pendingAllFilesCheck = false;
            if (isAllFilesGranted()) {
                toast(T("Akses semua file aktif."));
                if (homeVisible) showHome();
                else if (mode == MODE_NORMAL) loadCurrent();
            }
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private Button makeButton(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13);
        if (isDarkTheme()) {
            b.setTextColor(0xFFFFFFFF);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF2C2C30);
            bg.setCornerRadius(dp(10));
            b.setBackground(bg);
        }
        b.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        b.setLayoutParams(lp);
        return b;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(cBg());

        LinearLayout header = new LinearLayout(this);
        headerView = header;
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(cBg());
        header.setPadding(dp(8), dp(10), dp(8), dp(6));
        TextView backBtn = new TextView(this);
        backBtn.setText(T("←"));
        backBtn.setTextSize(26);
        backBtn.setTextColor(cText());
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        backBtn.setOnClickListener(v -> { if (selectionMode) exitSelection(); else goUp(); });
        header.addView(backBtn);
        headerTitle = new TextView(this);
        headerTitle.setText(T("Penyimpanan internal"));
        headerTitle.setTextSize(21);
        headerTitle.setTextColor(cText());
        headerTitle.setTypeface(Typeface.create(T("sans-serif-medium"), Typeface.NORMAL));
        headerTitle.setSingleLine(true);
        headerTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(headerTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        gridMode = prefs().getBoolean(T("view_grid"), false);
        viewToggleBtn = new ImageView(this);
        viewToggleBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        viewToggleBtn.setOnClickListener(v -> setGridMode(!gridMode));
        header.addView(viewToggleBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        updateViewToggleIcon();
        TextView searchBtn = new TextView(this);
        searchBtn.setText(T("🔍"));
        searchBtn.setTextSize(20);
        searchBtn.setGravity(Gravity.CENTER);
        searchBtn.setPadding(dp(10), dp(4), dp(6), dp(4));
        searchBtn.setOnClickListener(v -> {
            if (searchBox.getVisibility() == View.VISIBLE) {
                searchBox.setText(T(""));
                searchBox.setVisibility(View.GONE);
            } else {
                searchBox.setVisibility(View.VISIBLE);
                searchBox.requestFocus();
            }
        });
        header.addView(searchBtn);
        TextView menuBtn = new TextView(this);
        menuBtn.setText(T("⋮"));
        menuBtn.setTextSize(26);
        menuBtn.setTextColor(cText());
        menuBtn.setGravity(Gravity.CENTER);
        menuBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        menuBtn.setOnClickListener(v -> showOverflowMenu());
        header.addView(menuBtn);
        root.addView(header);

        selectionBar = buildSelectionBar();
        selectionBar.setVisibility(View.GONE);
        root.addView(selectionBar);

        statusView = new TextView(this);
        statusView.setTextColor(cSub());
        statusView.setTextSize(12);
        statusView.setPadding(dp(18), 0, dp(18), dp(2));
        root.addView(statusView);

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(6), dp(4), dp(6), dp(2));
        row.addView(makeButton(T("Penyimpanan"), v -> {
            if (!isAllFilesGranted()) requestAllFiles();
            showHome();
        }));
        row.addView(makeButton(T("ADB Langsung"), v -> adbButton(SDCARD + T("/Android/data"))));
        row.addView(makeButton(T("Android/data"), v -> gotoRestricted(SDCARD + T("/Android/data"))));
        row.addView(makeButton(T("Android/obb"), v -> gotoRestricted(SDCARD + T("/Android/obb"))));
        row.addView(makeButton(T("Download"), v -> {
            if (mode == MODE_SAF) mode = MODE_NORMAL;
            currentPath = SDCARD + T("/Download");
            loadCurrent();
        }));
        row.addView(makeButton(T("Panduan"), v -> showGuide()));
        scroll.addView(row);
        menuRowView = scroll;
        scroll.setVisibility(View.GONE);
        root.addView(scroll);

        homeScroll = new ScrollView(this);
        homeContent = new LinearLayout(this);
        homeContent.setOrientation(LinearLayout.VERTICAL);
        homeContent.setPadding(dp(18), dp(14), dp(18), dp(20));
        homeScroll.addView(homeContent);
        homeScroll.setVisibility(View.GONE);
        root.addView(homeScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        settingsScroll = new ScrollView(this);
        settingsScroll.setBackgroundColor(cSettingsBg());
        settingsContent = new LinearLayout(this);
        settingsContent.setOrientation(LinearLayout.VERTICAL);
        settingsContent.setPadding(dp(16), dp(14), dp(16), dp(24));
        settingsScroll.addView(settingsContent);
        settingsScroll.setVisibility(View.GONE);
        root.addView(settingsScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout pathRow = new LinearLayout(this);
        pathRowView = pathRow;
        pathRow.setOrientation(LinearLayout.HORIZONTAL);
        pathRow.setGravity(Gravity.CENTER_VERTICAL);
        pathRow.setPadding(dp(16), dp(8), dp(10), dp(8));
        TextView homeBtn = new TextView(this);
        homeBtn.setText(T("📱 Home"));
        homeBtn.setTextSize(16);
        homeBtn.setTextColor(0xFF2563EB);
        homeBtn.setOnClickListener(v -> showHome());
        pathRow.addView(homeBtn);
        pathView = new TextView(this);
        pathView.setTextSize(13);
        pathView.setTextColor(cSub());
        pathView.setSingleLine(true);
        pathView.setEllipsize(android.text.TextUtils.TruncateAt.START);
        LinearLayout.LayoutParams pathLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pathLp.setMargins(dp(10), 0, dp(6), 0);
        pathView.setLayoutParams(pathLp);
        pathRow.addView(pathView);
        root.addView(pathRow);

        searchBox = new EditText(this);
        searchBox.setHint(T("Cari nama di folder ini…"));
        searchBox.setVisibility(View.GONE);
        searchBox.setSingleLine(true);
        searchBox.setTextSize(14);
        searchBox.setTextColor(cText());
        searchBox.setHintTextColor(cSub());
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.setMargins(dp(10), dp(2), dp(10), dp(4));
        searchBox.setLayoutParams(searchLp);
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { applyFilter(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        root.addView(searchBox);

        progressBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setVisibility(View.GONE);
        root.addView(progressBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(4)));

        ListView list = new ListView(this);
        listView = list;
        list.setSelector(android.R.drawable.list_selector_background);
        list.setDivider(new ColorDrawable(cDivider()));
        list.setBackgroundColor(cBg());
        list.setDividerHeight(1);
        adapter = new ArrayAdapter<Entry>(this, android.R.layout.simple_list_item_1,
                android.R.id.text1, shownEntries) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView[] holder;
                ImageView thumb;
                LinearLayout rowLayout;
                if (convertView instanceof LinearLayout
                        && convertView.getTag() instanceof Object[]) {
                    rowLayout = (LinearLayout) convertView;
                    Object[] tag = (Object[]) convertView.getTag();
                    holder = (TextView[]) tag[0];
                    thumb = (ImageView) tag[1];
                } else {
                    rowLayout = new LinearLayout(MainActivity.this);
                    rowLayout.setOrientation(LinearLayout.HORIZONTAL);
                    rowLayout.setGravity(Gravity.CENTER_VERTICAL);
                    rowLayout.setPadding(dp(14), dp(15), dp(16), dp(15));
                    TextView icon = new TextView(MainActivity.this);
                    icon.setTextSize(40);
                    icon.setGravity(Gravity.CENTER);
                    FrameLayout iconBox = new FrameLayout(MainActivity.this);
                    iconBox.addView(icon, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
                    thumb = new ImageView(MainActivity.this);
                    thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    FrameLayout.LayoutParams thumbLp = new FrameLayout.LayoutParams(dp(64), dp(64));
                    thumbLp.gravity = Gravity.CENTER;
                    thumb.setLayoutParams(thumbLp);
                    thumb.setVisibility(View.GONE);
                    GradientDrawable thumbBg = new GradientDrawable();
                    thumbBg.setCornerRadius(dp(12));
                    thumb.setBackground(thumbBg);
                    thumb.setClipToOutline(true);
                    iconBox.addView(thumb);
                    rowLayout.addView(iconBox, new LinearLayout.LayoutParams(
                            dp(72), dp(64)));
                    LinearLayout texts = new LinearLayout(MainActivity.this);
                    texts.setOrientation(LinearLayout.VERTICAL);
                    TextView name = new TextView(MainActivity.this);
                    name.setTextSize(17);
                    name.setTextColor(cText());
                    name.setTypeface(Typeface.create(T("sans-serif-medium"), Typeface.NORMAL));
                    name.setSingleLine(true);
                    name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    texts.addView(name);
                    TextView detail = new TextView(MainActivity.this);
                    detail.setTextSize(13.5f);
                    detail.setTextColor(cSub());
                    detail.setPadding(0, dp(3), 0, 0);
                    texts.addView(detail);
                    rowLayout.addView(texts, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    TextView check = new TextView(MainActivity.this);
                    check.setTextSize(26);
                    check.setGravity(Gravity.CENTER);
                    check.setVisibility(View.GONE);
                    rowLayout.addView(check, new LinearLayout.LayoutParams(
                            dp(48), ViewGroup.LayoutParams.WRAP_CONTENT));
                    holder = new TextView[]{icon, name, detail, check};
                    rowLayout.setTag(new Object[]{holder, thumb, T("")});
                }
                Entry e = shownEntries.get(position);
                holder[0].setText(entryIcon(e));
                holder[1].setText(e.name);
                holder[2].setText(entryDetail(e));
                boolean selected = selectedEntries.containsKey(entryKey(e));
                holder[3].setVisibility(selectionMode ? View.VISIBLE : View.GONE);
                holder[3].setText(selected ? T("☑") : T("☐"));
                holder[3].setTextColor(selected ? 0xFF0B8A5F : 0xFF999999);
                rowLayout.setBackgroundColor(selected ? cSelBg() : Color.TRANSPARENT);
                loadThumbnail(e, holder[0], thumb, rowLayout);
                return rowLayout;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Entry e = shownEntries.get(position);
            if (selectionMode) toggleSelection(e);
            else onEntryClick(e);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            Entry e = shownEntries.get(position);
            if (selectionMode) toggleSelection(e);
            else enterSelection(e);
            return true;
        });


        GridView grid = new GridView(this);
        gridView = grid;
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(dp(8));
        grid.setVerticalSpacing(dp(8));
        grid.setPadding(dp(10), dp(8), dp(10), dp(84));
        grid.setClipToPadding(false);
        grid.setBackgroundColor(cBg());
        grid.setSelector(android.R.drawable.list_selector_background);
        gridAdapter = new ArrayAdapter<Entry>(this, android.R.layout.simple_list_item_1,
                android.R.id.text1, shownEntries) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView[] holder;
                ImageView thumb;
                LinearLayout cell;
                if (convertView instanceof LinearLayout
                        && convertView.getTag() instanceof Object[]) {
                    cell = (LinearLayout) convertView;
                    Object[] tag = (Object[]) convertView.getTag();
                    holder = (TextView[]) tag[0];
                    thumb = (ImageView) tag[1];
                } else {
                    cell = new LinearLayout(MainActivity.this);
                    cell.setOrientation(LinearLayout.VERTICAL);
                    cell.setGravity(Gravity.CENTER_HORIZONTAL);
                    cell.setPadding(dp(6), dp(10), dp(6), dp(8));
                    FrameLayout iconBox = new FrameLayout(MainActivity.this);
                    TextView icon = new TextView(MainActivity.this);
                    icon.setTextSize(52);
                    icon.setGravity(Gravity.CENTER);
                    iconBox.addView(icon, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
                    thumb = new ImageView(MainActivity.this);
                    thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    FrameLayout.LayoutParams thumbLp = new FrameLayout.LayoutParams(dp(84), dp(84));
                    thumbLp.gravity = Gravity.CENTER;
                    thumb.setLayoutParams(thumbLp);
                    thumb.setVisibility(View.GONE);
                    GradientDrawable thumbBg = new GradientDrawable();
                    thumbBg.setCornerRadius(dp(12));
                    thumb.setBackground(thumbBg);
                    thumb.setClipToOutline(true);
                    iconBox.addView(thumb);
                    TextView check = new TextView(MainActivity.this);
                    check.setTextSize(24);
                    check.setGravity(Gravity.CENTER);
                    check.setVisibility(View.GONE);
                    FrameLayout.LayoutParams checkLp = new FrameLayout.LayoutParams(dp(36), dp(36));
                    checkLp.gravity = Gravity.TOP | Gravity.END;
                    iconBox.addView(check, checkLp);
                    cell.addView(iconBox, new LinearLayout.LayoutParams(dp(92), dp(88)));
                    TextView name = new TextView(MainActivity.this);
                    name.setTextSize(13);
                    name.setTextColor(cText());
                    name.setGravity(Gravity.CENTER);
                    name.setMaxLines(2);
                    name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    cell.addView(name, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                    TextView detail = new TextView(MainActivity.this);
                    detail.setTextSize(11.5f);
                    detail.setTextColor(cSub());
                    detail.setGravity(Gravity.CENTER);
                    detail.setSingleLine(true);
                    detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    cell.addView(detail, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                    holder = new TextView[]{icon, name, detail, check};
                    cell.setTag(new Object[]{holder, thumb, T("")});
                }
                Entry e = shownEntries.get(position);
                holder[0].setText(entryIcon(e));
                holder[1].setText(e.name);
                holder[2].setText(e.isDir
                        ? (e.itemCount >= 0 ? e.itemCount + T(" Items") : T("Folder"))
                        : formatSize(e.size));
                boolean selected = selectedEntries.containsKey(entryKey(e));
                holder[3].setVisibility(selectionMode ? View.VISIBLE : View.GONE);
                holder[3].setText(selected ? T("☑") : T("☐"));
                holder[3].setTextColor(selected ? 0xFF0B8A5F : 0xFF999999);
                GradientDrawable cellBg = new GradientDrawable();
                cellBg.setColor(selected ? cSelBg() : cCard());
                cellBg.setCornerRadius(dp(14));
                cell.setBackground(cellBg);
                loadThumbnail(e, holder[0], thumb, cell);
                return cell;
            }
        };
        grid.setAdapter(gridAdapter);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            Entry e = shownEntries.get(position);
            if (selectionMode) toggleSelection(e);
            else onEntryClick(e);
        });
        grid.setOnItemLongClickListener((parent, view, position, id) -> {
            Entry e = shownEntries.get(position);
            if (selectionMode) toggleSelection(e);
            else enterSelection(e);
            return true;
        });
        applyViewMode();

        FrameLayout listFrame = new FrameLayout(this);
        listFrameView = listFrame;
        listFrame.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        listFrame.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fabButton = new Button(this);
        fabButton.setText(T("+"));
        fabButton.setTextSize(30);
        fabButton.setTextColor(Color.WHITE);
        GradientDrawable fabBg = new GradientDrawable();
        fabBg.setColor(0xFF2F7CF6);
        fabBg.setCornerRadius(dp(20));
        fabButton.setBackground(fabBg);
        fabButton.setOnClickListener(v -> showFabMenu());
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(dp(64), dp(64));
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.setMargins(0, 0, dp(20), dp(22));
        listFrame.addView(fabButton, fabLp);
        bottomView = fabButton;
        root.addView(listFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        selectionBottomBar = buildSelectionBottomBar();
        selectionBottomBar.setVisibility(View.GONE);
        root.addView(selectionBottomBar);

        copyDestBar = buildCopyDestBar();
        copyDestBar.setVisibility(View.GONE);
        root.addView(copyDestBar);

        setContentView(root);
    }

    private void notifyAdapters() {
        if (adapter != null) adapter.notifyDataSetChanged();
        if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
    }

    /** Ikon toggle: tampilan grid -> ikon garis 3 (daftar);
     *  tampilan daftar -> ikon kotak-kotak (grid), seperti gambar referensi. */
    private void updateViewToggleIcon() {
        if (viewToggleBtn == null) return;
        viewToggleBtn.setImageDrawable(new ViewModeDrawable(cText(), !gridMode));
        viewToggleBtn.setContentDescription(
                gridMode ? T("Tampilan daftar") : T("Tampilan grid"));
    }

    private void applyViewMode() {
        if (listView != null) listView.setVisibility(gridMode ? View.GONE : View.VISIBLE);
        if (gridView != null) gridView.setVisibility(gridMode ? View.VISIBLE : View.GONE);
        updateViewToggleIcon();
    }

    private void setGridMode(boolean grid) {
        gridMode = grid;
        prefs().edit().putBoolean(T("view_grid"), grid).apply();
        applyViewMode();
        notifyAdapters();
    }

    private String entryDetail(Entry e) {
        String date = e.modified > 0
                ? DATE_FORMAT.format(new Date(e.modified))
                : T("-");
        if (e.isDir) {
            return (e.itemCount >= 0 ? e.itemCount + T(" Items") : T("Folder")) + T(" • ") + date;
        }
        return formatSize(e.size) + T(" • ") + date;
    }

    private String entryIcon(Entry e) {
        if (e.isDir) return T("📁");
        String name = e.name == null ? T("") : e.name.toLowerCase(Locale.ROOT);
        if (name.endsWith(T(".jpg")) || name.endsWith(T(".jpeg")) || name.endsWith(T(".png"))
                || name.endsWith(T(".gif")) || name.endsWith(T(".webp"))) return T("🖼️");
        if (name.endsWith(T(".mp4")) || name.endsWith(T(".mkv")) || name.endsWith(T(".mov"))
                || name.endsWith(T(".avi")) || name.endsWith(T(".webm"))) return T("🎬");
        if (name.endsWith(T(".mp3")) || name.endsWith(T(".wav")) || name.endsWith(T(".ogg"))
                || name.endsWith(T(".m4a")) || name.endsWith(T(".flac"))) return T("🎵");
        if (name.endsWith(T(".apk"))) return T("🤖");
        if (name.endsWith(T(".zip")) || name.endsWith(T(".rar")) || name.endsWith(T(".7z"))) return T("📦");
        if (name.endsWith(T(".pdf"))) return T("📕");
        if (name.endsWith(T(".txt")) || name.endsWith(T(".md")) || name.endsWith(T(".log"))) return T("📄");
        return T("📄");
    }

    private String folderTitle() {
        if (virtualTitle != null) return virtualTitle;
        if (mode == MODE_SAF) return displayPath();
        if (currentPath.equals(SDCARD)) return T("Penyimpanan internal");
        if (currentPath.matches(T("/storage/[^/]+"))) return T("Kartu SD / USB");
        if (currentPath.endsWith(T("/Android/data"))) return T("Android/data");
        if (currentPath.endsWith(T("/Android/obb"))) return T("Android/obb");
        String name = new File(currentPath).getName();
        return name == null || name.isEmpty() ? currentPath : name;
    }

    private void refreshCurrent() {
        if (virtualTitle == null) {
            loadCurrent();
        } else if (virtualTitle.equals(T("Terbaru"))) {
            openRecent();
        } else if (virtualTitle.equals(T("Favorit"))) {
            openFavorites();
        } else if (virtualTitle.startsWith(T("Hasil cari: "))) {
            searchAllFiles(virtualTitle.substring(T("Hasil cari: ").length()));
        } else {
            openCategory(virtualTitle);
        }
    }

    private void showOverflowMenu() {
        String[] options = {T("Halaman utama"), T("Pengaturan"), T("ADB Langsung"),
                T("Download"), T("Periksa pembaruan"), T("Muat ulang"), T("Panduan")};
        new AlertDialog.Builder(this)
                .setTitle(T("FileBebas"))
                .setItems(options, (d, which) -> {
                    switch (which) {
                        case 0: showHome(); break;
                        case 1: showSettings(); break;
                        case 2: adbButton(SDCARD + T("/Android/data")); break;
                        case 3:
                            mode = MODE_NORMAL;
                            currentPath = SDCARD + T("/Download");
                            loadCurrent();
                            break;
                        case 4: checkForUpdate(true); break;
                        case 5: refreshCurrent(); break;
                        default: showGuide(); break;
                    }
                })
                .show();
    }

    private void showFabMenu() {
        List<String> options = new ArrayList<>();
        options.add(T("📁  Folder baru"));
        options.add(T("📄  File baru"));
        if (clipPath != null || clipSafUri != null) {
            options.add(T("📋  Tempel: ") + clipName);
        }
        new AlertDialog.Builder(this)
                .setTitle(folderTitle())
                .setItems(options.toArray(new String[0]), (d, which) -> {
                    String choice = options.get(which);
                    if (choice.contains(T("Folder baru"))) createFolderDialog();
                    else if (choice.contains(T("File baru"))) createFileDialog();
                    else pasteClipboard();
                })
                .show();
    }

    static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + T(" B");
        String[] units = {T("KB"), T("MB"), T("GB"), T("TB")};
        double v = bytes;
        int i = -1;
        while (v >= 1024 && i < units.length - 1) {
            v /= 1024;
            i++;
        }
        return String.format(Locale.US, T("%.1f %s"), v, units[i]);
    }

    private void toast(String msg) {
        runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
    }

    private void updateStatus() {
        if (statusView == null) return;
        String modeText;
        if (mode == MODE_ADB) {
            modeText = T("Mode: ADB Langsung (tanpa Shizuku/root) — bisa Android/data & Android/obb");
        } else if (mode == MODE_SHIZUKU) {
            modeText = T("Mode: Shizuku (tanpa root) — bisa Android/data & Android/obb");
        } else if (mode == MODE_SAF) {
            modeText = T("Mode: Izin Folder (SAF) — folder pilihan Anda, izin diingat");
        } else {
            modeText = T("Akses semua file: ") + (isAllFilesGranted() ? T("AKTIF") : T("belum aktif"));
        }
        statusView.setText(modeText + T(" • ") + allEntries.size() + T(" item")
                + T(" • tekan lama file untuk memilih"));
        if (headerTitle != null) headerTitle.setText(folderTitle());
        if (pathView != null) {
            pathView.setText(virtualTitle != null ? virtualTitle
                    : currentPath.equals(SDCARD) ? T("Penyimpanan internal") : displayPath());
        }
        if (pasteButton != null) {
            pasteButton.setEnabled(clipPath != null || clipSafUri != null);
            pasteButton.setText(clipName == null ? T("Tempel")
                    : (clipCut ? T("Tempel (pindah): ") : T("Tempel: ")) + clipName);
        }
    }

    private String displayPath() {
        if (virtualTitle != null) return virtualTitle;
        if (mode == MODE_SAF) {
            StringBuilder sb = new StringBuilder(T("📂 "));
            for (int i = 0; i < safNameStack.size(); i++) {
                if (i > 0) sb.append(T(" / "));
                sb.append(safNameStack.get(i));
            }
            return sb.toString();
        }
        return currentPath;
    }

    // ------------------------------------------------------------- Navigasi

    private void goUp() {
        if (virtualTitle != null) {
            showHome();
            return;
        }
        if (mode != MODE_SAF && (currentPath.equals(SDCARD)
                || currentPath.matches(T("/storage/[^/]+")))) {
            showHome();
            return;
        }
        if (mode == MODE_SAF) {
            if (safStack.size() > 1) {
                safStack.remove(safStack.size() - 1);
                safNameStack.remove(safNameStack.size() - 1);
                safDocUri = safStack.get(safStack.size() - 1);
                loadCurrent();
            } else {
                toast(T("Sudah di folder teratas yang Anda izinkan."));
            }
            return;
        }
        String parent = new File(currentPath).getParent();
        if (parent == null || currentPath.equals(T("/"))) {
            toast(T("Sudah di paling atas."));
            return;
        }
        if (mode == MODE_NORMAL && !currentPath.startsWith(SDCARD)) {
            currentPath = SDCARD;
        } else if (mode == MODE_NORMAL && currentPath.equals(SDCARD)) {
            showHome();
            return;
        } else {
            currentPath = parent;
        }
        loadCurrent();
    }

    private void onEntryClick(Entry e) {
        if (e.isDir) {
            if (mode == MODE_SAF) {
                safDocUri = e.uri;
                safStack.add(e.uri);
                safNameStack.add(e.name);
            } else {
                currentPath = e.path;
            }
            searchBox.setText(T(""));
            loadCurrent();
        } else if (isTextFile(e.name) && e.size <= MAX_EDIT_BYTES) {
            editTextFile(e);
        } else {
            openEntry(e);
        }
    }

    private void loadCurrent() {
        virtualTitle = null;
        showBrowser();
        updateStatus();
        // Snapshot: klik folder berikutnya tidak boleh mengubah target
        // pemuatan yang sedang berjalan, dan hasil lama tidak boleh
        // menimpa hasil klik terakhir.
        final int generation = ++loadGeneration;
        final int modeSnapshot = mode;
        final String pathSnapshot = currentPath;
        final Uri safSnapshot = safDocUri;
        if (progressBar != null) progressBar.setVisibility(View.VISIBLE);
        new Thread(() -> {
            List<Entry> result = new ArrayList<>();
            String error = null;
            try {
                if (modeSnapshot == MODE_SAF) {
                    result = listSaf(safSnapshot);
                } else if (modeSnapshot == MODE_SHIZUKU || modeSnapshot == MODE_ADB) {
                    if (modeSnapshot == MODE_SHIZUKU && fileService == null) {
                        error = T("Shizuku belum terhubung.");
                    } else {
                        String[] lines = modeSnapshot == MODE_ADB
                                ? AdbShell.list(this, pathSnapshot)
                                : fileService.list(pathSnapshot);
                        if (lines == null) {
                            error = T("Folder tidak bisa dibaca (tidak ada, atau shell pun ditolak).");
                        } else {
                            for (String line : lines) {
                                String[] p = line.split(T("\t"), 5);
                                if (p.length < 4) continue;
                                Entry e = new Entry();
                                e.isDir = p[0].equals(T("1"));
                                e.size = parseLong(p[1]);
                                long modifiedRaw = parseLong(p[2]);
                                e.modified = modifiedRaw > 0 && modifiedRaw < 100000000000L
                                        ? modifiedRaw * 1000L : modifiedRaw;
                                if (p.length > 4) e.itemCount = (int) parseLong(p[4]);
                                e.name = p[3];
                                e.path = joinPath(pathSnapshot, e.name);
                                result.add(e);
                            }
                        }
                    }
                } else {
                    File dir = new File(pathSnapshot);
                    File[] files = dir.listFiles();
                    if (files == null) {
                        error = dir.exists()
                                ? T("Folder ini dibatasi Android untuk mode biasa.")
                                : T("Folder tidak ditemukan.");
                    } else {
                        for (File f : files) {
                            Entry e = new Entry();
                            e.name = f.getName();
                            e.path = f.getAbsolutePath();
                            e.isDir = f.isDirectory();
                            e.size = e.isDir ? 0 : f.length();
                            e.modified = f.lastModified();
                            if (e.isDir) {
                                String[] children = f.list();
                                e.itemCount = children == null ? -1 : children.length;
                            }
                            result.add(e);
                        }
                    }
                }
            } catch (Exception ex) {
                error = T("Gagal membaca: ") + ex.getMessage();
            }
            sortEntries(result);
            final List<Entry> finalResult = result;
            final String finalError = error;
            runOnUiThread(() -> {
                if (generation != loadGeneration) return; // hasil klik lama
                if (progressBar != null) progressBar.setVisibility(View.GONE);
                allEntries.clear();
                allEntries.addAll(finalResult);
                applyFilter();
                updateStatus();
                if (finalError != null) {
                    boolean restricted = pathSnapshot.contains(T("/Android/data"))
                            || pathSnapshot.contains(T("/Android/obb"));
                    if (restricted && modeSnapshot == MODE_NORMAL) {
                        showRestrictedDialog(pathSnapshot);
                    } else {
                        toast(finalError);
                    }
                } else if (modeSnapshot == MODE_NORMAL
                        && (pathSnapshot.equals(SDCARD + T("/Android/data"))
                        || pathSnapshot.equals(SDCARD + T("/Android/obb")))) {
                    // Mode biasa hanya melihat folder milik FileBebas sendiri
                    showRestrictedDialog(pathSnapshot);
                }
            });
        }).start();
    }

    private void applyFilter() {
        sortEntries(allEntries);
        boolean showHidden = prefs().getBoolean(T("show_hidden"), true);
        String q = searchBox == null ? T("") : searchBox.getText().toString().trim().toLowerCase();
        shownEntries.clear();
        for (Entry e : allEntries) {
            if (!showHidden && e.name.startsWith(T("."))) continue;
            if (q.isEmpty() || e.name.toLowerCase().contains(q)) shownEntries.add(e);
        }
        notifyAdapters();
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (Exception e) {
            return 0;
        }
    }

    private static String joinPath(String dir, String name) {
        return dir.endsWith(T("/")) ? dir + name : dir + T("/") + name;
    }

    private void gotoRestricted(String path) {
        if (AdbShell.isConnected()) {
            mode = MODE_ADB;
            currentPath = path;
            loadCurrent();
        } else if (fileService != null) {
            mode = MODE_SHIZUKU;
            currentPath = path;
            loadCurrent();
        } else {
            showRestrictedDialog(path);
        }
    }

    private void showRestrictedDialog(String path) {
        new AlertDialog.Builder(this)
                .setTitle(T("Folder ini dibatasi Android 14"))
                .setMessage(T("Di Android 11 ke atas, aplikasi biasa — termasuk yang sudah ")
                        + T("punya izin \"Akses semua file\" — tidak boleh masuk ke:\n\n")
                        + path + T("\n\n")
                        + T("Tanpa root, jalan resminya lewat ADB Wireless Debugging. ")
                        + T("FileBebas membawa klien ADB sendiri, jadi Anda TIDAK perlu ")
                        + T("install Shizuku dan tidak perlu komputer: cukup nyalakan ")
                        + T("Wireless Debugging dan masukkan kode pairing 6 digit sekali.\n\n")
                        + T("Catatan: data privat di /data/data milik aplikasi lain tetap ")
                        + T("tidak bisa dibuka tanpa root — itu memang dikunci Android."))
                .setPositiveButton(T("ADB Langsung"), (d, w) -> adbButton(path))
                .setNegativeButton(T("Nanti saja"), null)
                .show();
    }

    // ------------------------------------------------- Akses semua file

    private boolean isAllFilesGranted() {
        return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
    }

    private void requestAllFiles() {
        if (isAllFilesGranted()) {
            toast(T("Akses semua file sudah aktif."));
            mode = MODE_NORMAL;
            currentPath = SDCARD;
            loadCurrent();
            return;
        }
        pendingAllFilesCheck = true;
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
            intent.setData(Uri.parse(T("package:") + getPackageName()));
            startActivity(intent);
            toast(T("Aktifkan \"Izinkan akses untuk mengelola semua file\", lalu kembali."));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Exception e2) {
                toast(T("Buka Pengaturan > Aplikasi > FileBebas > Izin > File dan media."));
            }
        }
    }

    // ------------------------------------------------------------- SAF

    private void safButton() {
        String saved = getSharedPreferences(T("filebebas"), MODE_PRIVATE)
                .getString(T("saf_uri"), null);
        if (saved == null) {
            pickSafFolder();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(T("Izin Folder"))
                .setMessage(T("Folder yang pernah Anda izinkan tersimpan dan izinnya ")
                        + T("tetap berlaku setelah aplikasi ditutup / HP direstart."))
                .setPositiveButton(T("Buka folder tersimpan"), (d, w) -> openSafTree(Uri.parse(saved)))
                .setNeutralButton(T("Pilih folder lain"), (d, w) -> pickSafFolder())
                .setNegativeButton(T("Batal"), null)
                .show();
    }

    private void pickSafFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_SAF_TREE);
            toast(T("Pilih foldernya, lalu tekan \"Gunakan folder ini\" / Izinkan. ")
                    + T("Android 14 menolak memilih Android/data & Android/obb di sini — ")
                    + T("untuk itu pakai Shizuku."));
        } catch (Exception e) {
            toast(T("Pemilih folder sistem tidak tersedia di HP ini."));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SAF_TREE && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            Uri treeUri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            getSharedPreferences(T("filebebas"), MODE_PRIVATE).edit()
                    .putString(T("saf_uri"), treeUri.toString()).apply();
            openSafTree(treeUri);
        }
    }

    private void openSafTree(Uri treeUri) {
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            safTreeUri = treeUri;
            safDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
            safStack.clear();
            safNameStack.clear();
            safStack.add(safDocUri);
            safNameStack.add(querySafName(safDocUri));
            mode = MODE_SAF;
            loadCurrent();
        } catch (Exception e) {
            toast(T("Folder izin tidak bisa dibuka lagi. Pilih ulang lewat tombol Izin Folder."));
        }
    }

    private String querySafName(Uri docUri) {
        try (Cursor c = getContentResolver().query(docUri,
                new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (Exception ignored) {
        }
        return T("Folder izin");
    }

    private List<Entry> listSaf(Uri parentDocUri) {
        List<Entry> out = new ArrayList<>();
        String parentId = DocumentsContract.getDocumentId(parentDocUri);
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(safTreeUri, parentId);
        String[] cols = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED};
        try (Cursor c = getContentResolver().query(childrenUri, cols, null, null, null)) {
            if (c == null) return out;
            while (c.moveToNext()) {
                Entry e = new Entry();
                String docId = c.getString(0);
                e.name = c.getString(1) == null ? T("(tanpa nama)") : c.getString(1);
                String mime = c.getString(2);
                e.isDir = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                e.size = c.isNull(3) ? 0 : c.getLong(3);
                e.modified = c.isNull(4) ? 0 : c.getLong(4);
                e.uri = DocumentsContract.buildDocumentUriUsingTree(safTreeUri, docId);
                out.add(e);
            }
        }
        return out;
    }

    // ---------------------------------------------------------- Shizuku

    private boolean isShizukuRunning() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isShizukuInstalled() {
        try {
            getPackageManager().getPackageInfo(SHIZUKU_PKG, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Dialog berisi penjelasan + tombol-tombol pilihan (pengganti setMessage+setItems). */
    private void optionsDialog(String title, String message, String[] options,
                               java.util.function.IntConsumer onChoice) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        wrap.setPadding(pad, dp(12), pad, dp(8));
        TextView text = new TextView(this);
        text.setText(message);
        text.setTextSize(15);
        wrap.addView(text);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(new ScrollView(this) {{ addView(wrap); }})
                .setNegativeButton(T("Nanti saja"), null)
                .create();
        for (int i = 0; i < options.length; i++) {
            final int index = i;
            Button button = new Button(this);
            button.setText(options[i]);
            button.setAllCaps(false);
            button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(8), 0, 0);
            button.setLayoutParams(lp);
            button.setOnClickListener(v -> {
                dialog.dismiss();
                onChoice.accept(index);
            });
            wrap.addView(button);
        }
        dialog.show();
    }

    private void ensureShizuku(String targetPath) {
        pendingShizukuPath = targetPath;
        if (!isShizukuRunning()) {
            String[] options = isShizukuInstalled()
                    ? new String[]{T("Buka aplikasi Shizuku"), T("Panduan menyalakan (tanpa root)")}
                    : new String[]{T("Install Shizuku (Play Store)"), T("Panduan menyalakan (tanpa root)")};
            optionsDialog(T("Shizuku belum menyala"),
                    T("Mode ini tanpa root dan tanpa komputer. Shizuku ")
                            + T("dinyalakan lewat Wireless Debugging di Android 14, ")
                            + T("lalu FileBebas bisa masuk Android/data & Android/obb.\n\n")
                            + T("Setelah HP direstart, Shizuku perlu dinyalakan lagi ")
                            + T("(itu aturan Android untuk mode tanpa root)."),
                    options, which -> {
                        if (which == 1) {
                            showGuide();
                        } else if (isShizukuInstalled()) {
                            Intent launch = getPackageManager()
                                    .getLaunchIntentForPackage(SHIZUKU_PKG);
                            if (launch != null) startActivity(launch);
                            else toast(T("Tidak bisa membuka Shizuku."));
                        } else {
                            openUrl(T("market://details?id=") + SHIZUKU_PKG,
                                    T("https://shizuku.rikka.app/download/"));
                        }
                    });
            return;
        }
        try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                bindShizukuService();
            } else {
                Shizuku.requestPermission(REQ_SHIZUKU_PERM);
                toast(T("Izinkan FileBebas di jendela Shizuku yang muncul."));
            }
        } catch (Throwable t) {
            toast(T("Shizuku bermasalah: ") + t.getMessage());
        }
    }

    private void bindShizukuService() {
        if (fileService != null) {
            mode = MODE_SHIZUKU;
            currentPath = pendingShizukuPath != null
                    ? pendingShizukuPath : SDCARD + T("/Android/data");
            pendingShizukuPath = null;
            loadCurrent();
            return;
        }
        try {
            Shizuku.bindUserService(shizukuArgs(), serviceConnection);
            toast(T("Menghubungkan ke Shizuku…"));
        } catch (Throwable t) {
            toast(T("Gagal menghubungkan Shizuku: ") + t.getMessage());
        }
    }

    private void openUrl(String primary, String fallback) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(primary)));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fallback)));
            } catch (Exception ignored) {
                toast(T("Tidak bisa membuka tautan."));
            }
        }
    }

    // ------------------------------------------------------- Operasi file

    private Uri clipSafTreeUri;

    private interface BoolTask {
        boolean run() throws Exception;
    }

    private void runOp(String successMsg, BoolTask task) {
        new Thread(() -> {
            boolean ok = false;
            String err = null;
            try {
                ok = task.run();
            } catch (Exception e) {
                err = e.getMessage();
            }
            final boolean finalOk = ok;
            final String finalErr = err;
            runOnUiThread(() -> {
                toast(finalOk ? successMsg
                        : T("Gagal") + (finalErr == null ? T(". Folder mungkin dilindungi.") : T(": ") + finalErr));
                if (settingsVisible) { /* pemanggil menyegarkan halaman Pengaturan */ }
                else if (homeVisible) showHome();
                else refreshCurrent();
            });
        }).start();
    }


    // ------------------------------------------- Mode pilih & thumbnail

    private String entryKey(Entry e) {
        return e.path != null ? e.path : String.valueOf(e.uri);
    }

    /** Bilah atas mode pilih: jumlah/ukuran di kiri, "Pilih semua"
     *  dengan kotak centang di kanan. Aksi-aksinya ada di bilah bawah. */
    private View buildSelectionBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(cSelBg());
        bar.setPadding(dp(16), dp(8), dp(8), dp(8));
        selectionInfo = new TextView(this);
        selectionInfo.setTextSize(16);
        selectionInfo.setTextColor(isDarkTheme() ? 0xFF7FE3B8 : 0xFF0B5C3F);
        selectionInfo.setTypeface(Typeface.create(T("sans-serif-medium"), Typeface.NORMAL));
        bar.addView(selectionInfo, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout selectAll = new LinearLayout(this);
        selectAll.setOrientation(LinearLayout.HORIZONTAL);
        selectAll.setGravity(Gravity.CENTER_VERTICAL);
        selectAll.setPadding(dp(10), dp(6), dp(8), dp(6));
        TextView selectAllLabel = new TextView(this);
        selectAllLabel.setText(T("Pilih semua"));
        selectAllLabel.setTextSize(15);
        selectAllLabel.setTextColor(isDarkTheme() ? 0xFF7FE3B8 : 0xFF0B5C3F);
        selectAll.addView(selectAllLabel);
        selectAllCheck = new TextView(this);
        selectAllCheck.setText(T("☐"));
        selectAllCheck.setTextSize(26);
        selectAllCheck.setGravity(Gravity.CENTER);
        selectAllCheck.setPadding(dp(6), 0, 0, 0);
        selectAll.addView(selectAllCheck);
        selectAll.setContentDescription(T("Pilih semua"));
        selectAll.setOnClickListener(v -> selectionAction(T("Pilih semua")));
        bar.addView(selectAll);
        return bar;
    }

    /** Bilah bawah mode pilih: ikon saja tanpa tulisan —
     *  Salin, Potong, Bagikan, Hapus, Lainnya, Batal. */
    private View buildSelectionBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(cSelBg());
        bar.setPadding(dp(6), dp(4), dp(6), dp(8));
        String[] labels = {T("Salin"), T("Potong"), T("Bagikan"),
                T("Hapus"), T("Lainnya"), T("Batal")};
        int[] kinds = {SelectionIconDrawable.COPY, SelectionIconDrawable.CUT,
                SelectionIconDrawable.SHARE, SelectionIconDrawable.DELETE,
                SelectionIconDrawable.MORE, SelectionIconDrawable.CLOSE};
        for (int i = 0; i < labels.length; i++) {
            final String label = labels[i];
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(new SelectionIconDrawable(
                    isDarkTheme() ? 0xFF7FE3B8 : 0xFF0B5C3F, kinds[i]));
            icon.setPadding(dp(14), dp(10), dp(14), dp(10));
            icon.setContentDescription(label);
            if (Build.VERSION.SDK_INT >= 26) icon.setTooltipText(label);
            icon.setOnClickListener(v -> selectionAction(label));
            bar.addView(icon, new LinearLayout.LayoutParams(0, dp(56), 1f));
        }
        return bar;
    }

    private void enterSelection(Entry e) {
        selectionMode = true;
        selectedEntries.clear();
        selectedEntries.put(entryKey(e), e);
        if (selectionBar != null) selectionBar.setVisibility(View.VISIBLE);
        if (selectionBottomBar != null) selectionBottomBar.setVisibility(View.VISIBLE);
        if (fabButton != null) fabButton.setVisibility(View.GONE);
        updateCopyDestBar();
        updateSelectionInfo();
        notifyAdapters();
        toast(T("Mode pilih: ketuk file lain untuk menambah, atau Pilih semua."));
    }

    private void exitSelection() {
        selectionMode = false;
        selectedEntries.clear();
        if (selectionBar != null) selectionBar.setVisibility(View.GONE);
        if (selectionBottomBar != null) selectionBottomBar.setVisibility(View.GONE);
        if (fabButton != null && !homeVisible && !settingsVisible) {
            fabButton.setVisibility(View.VISIBLE);
        }
        updateCopyDestBar();
        notifyAdapters();
    }

    private void toggleSelection(Entry e) {
        String key = entryKey(e);
        if (selectedEntries.containsKey(key)) selectedEntries.remove(key);
        else selectedEntries.put(key, e);
        if (selectedEntries.isEmpty()) {
            exitSelection();
            return;
        }
        updateSelectionInfo();
        notifyAdapters();
    }

    private void updateSelectionInfo() {
        long total = 0;
        for (Entry e : selectedEntries.values()) if (!e.isDir) total += e.size;
        if (selectionInfo != null) {
            selectionInfo.setText(selectedEntries.size() + T(" dipilih • ") + formatSize(total));
        }
        if (selectAllCheck != null) {
            boolean all = !shownEntries.isEmpty()
                    && selectedEntries.size() >= shownEntries.size();
            selectAllCheck.setText(all ? T("☑") : T("☐"));
            selectAllCheck.setTextColor(all ? 0xFF0B8A5F : 0xFF999999);
        }
    }

    private void selectionAction(String label) {
        List<Entry> items = new ArrayList<>(selectedEntries.values());
        switch (Lang.key(label)) {
            case "Pilih semua":
                if (selectedEntries.size() >= shownEntries.size()) {
                    exitSelection();
                } else {
                    for (Entry e : shownEntries) selectedEntries.put(entryKey(e), e);
                    updateSelectionInfo();
                    notifyAdapters();
                }
                break;
            case "Salin":
                setClipboardSelection(items, false);
                exitSelection();
                break;
            case "Potong":
                setClipboardSelection(items, true);
                exitSelection();
                break;
            case "Bagikan":
                shareSelection(items);
                break;
            case "Hapus":
                deleteSelection(items);
                break;
            case "Lainnya":
                if (items.size() == 1) showEntryMenu(items.get(0));
                else toast(T("Pilih satu file saja untuk menu lainnya."));
                break;
            default:
                exitSelection();
        }
    }

    private void setClipboardSelection(List<Entry> items, boolean cut) {
        clipPaths.clear();
        clipNames.clear();
        clipDirs.clear();
        clipSizes.clear();
        clipSafUris.clear();
        for (Entry e : items) {
            clipNames.add(e.name);
            clipDirs.add(e.isDir);
            clipSizes.add(e.size);
            if (mode == MODE_SAF) clipSafUris.add(e.uri);
            else clipPaths.add(e.path);
        }
        clipName = items.size() == 1 ? items.get(0).name : items.size() + T(" file");
        clipIsDir = items.size() == 1 && items.get(0).isDir;
        clipCut = cut;
        clipMode = mode;
        clipPath = clipPaths.isEmpty() ? null : clipPaths.get(0);
        clipSafUri = clipSafUris.isEmpty() ? null : clipSafUris.get(0);
        clipSafTreeUri = mode == MODE_SAF ? safTreeUri : null;
        updateStatus();
        toast((cut ? T("Dipotong: ") : T("Disalin: ")) + clipName
                + T(". Pindah ke folder tujuan lalu tekan tombol + > Tempel."));
    }


    private void shareEntry(Entry e) {
        if (isPrivilegedMode()) {
            toast(T("File di folder terbatas tidak bisa dibagikan langsung. ")
                    + T("Salin dulu ke Download, lalu bagikan dari sana."));
            return;
        }
        List<Entry> items = new ArrayList<>();
        if (!e.isDir) {
            items.add(e);
        } else if (mode == MODE_SAF) {
            collectSafFiles(safTreeUri, e.uri, items, 100);
        } else {
            collectLocalFiles(new File(e.path), items, 100);
        }
        if (items.isEmpty()) {
            toast(T("Folder ini kosong, tidak ada file untuk dibagikan."));
            return;
        }
        if (items.size() >= 100) {
            toast(T("Membagikan 100 file pertama dari folder ini."));
        }
        shareSelection(items);
    }

    private void collectLocalFiles(File dir, List<Entry> out, int max) {
        if (out.size() >= max) return;
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File kid : kids) {
            if (out.size() >= max) return;
            if (kid.isDirectory()) {
                collectLocalFiles(kid, out, max);
            } else {
                Entry entry = new Entry();
                entry.name = kid.getName();
                entry.path = kid.getAbsolutePath();
                entry.isDir = false;
                entry.size = kid.length();
                out.add(entry);
            }
        }
    }

    private void collectSafFiles(Uri treeUri, Uri parent, List<Entry> out, int max) {
        if (out.size() >= max) return;
        for (Entry child : listSaf(treeUri, parent)) {
            if (out.size() >= max) return;
            if (child.isDir) collectSafFiles(treeUri, child.uri, out, max);
            else out.add(child);
        }
    }

    private void shareSelection(List<Entry> items) {
        if (isPrivilegedMode()) {
            toast(T("File di folder terbatas tidak bisa dibagikan langsung. ")
                    + T("Salin dulu ke Download, lalu bagikan dari sana."));
            return;
        }
        ArrayList<Uri> uris = new ArrayList<>();
        for (Entry e : items) {
            if (e.isDir) continue;
            uris.add(mode == MODE_SAF ? e.uri : SimpleProvider.uriFor(new File(e.path)));
        }
        if (uris.isEmpty()) {
            toast(T("Pilih file untuk dibagikan (folder tidak bisa dibagikan)."));
            return;
        }
        Intent intent = new Intent(uris.size() == 1
                ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
        intent.setType(T("*/*"));
        if (uris.size() == 1) intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        else intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ClipData clip = ClipData.newUri(getContentResolver(), T("file"), uris.get(0));
        for (int i = 1; i < uris.size(); i++) {
            clip.addItem(new ClipData.Item(uris.get(i)));
        }
        intent.setClipData(clip);
        try {
            startActivity(Intent.createChooser(intent, T("Bagikan file")));
        } catch (Exception ex) {
            toast(T("Tidak ada aplikasi untuk membagikan file ini."));
        }
    }

    private void deleteSelection(List<Entry> items) {
        final boolean toTrash = mode == MODE_NORMAL;
        new AlertDialog.Builder(this)
                .setTitle(T("Hapus ") + items.size() + T(" item?"))
                .setMessage(toTrash
                        ? T("Semua yang dipilih dipindah ke Sampah dan bisa dipulihkan ")
                                + T("lewat Pengaturan > Sampah.")
                        : T("PERINGATAN: di mode ini penghapusan bersifat PERMANEN ")
                                + T("dan tidak bisa dikembalikan (tidak masuk Sampah)."))
                .setPositiveButton(T("Hapus"), (d, w) -> {
                    exitSelection();
                    runOp(toTrash ? items.size() + T(" item masuk Sampah")
                            : items.size() + T(" item terhapus"), () -> {
                        int done = 0;
                        for (Entry e : items) {
                            if (e.path != null && AdbShell.isProtectedRoot(e.path)) continue;
                            boolean ok;
                            if (mode == MODE_SAF) {
                                ok = DocumentsContract.deleteDocument(
                                        getContentResolver(), e.uri);
                            } else if (isPrivilegedMode()) {
                                ok = privDelete(e.path);
                            } else {
                                ok = moveToTrash(new File(e.path));
                            }
                            if (ok) done++;
                        }
                        return done == items.size();
                    });
                })
                .setNegativeButton(T("Batal"), null)
                .show();
    }

    private boolean isImageName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(T(".jpg")) || n.endsWith(T(".jpeg")) || n.endsWith(T(".png"))
                || n.endsWith(T(".gif")) || n.endsWith(T(".webp")) || n.endsWith(T(".bmp"));
    }

    private boolean isVideoName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(T(".mp4")) || n.endsWith(T(".mkv")) || n.endsWith(T(".mov"))
                || n.endsWith(T(".avi")) || n.endsWith(T(".webm")) || n.endsWith(T(".3gp"));
    }


    private Bitmap mediaStoreThumbnail(String path) {
        try {
            Uri collection = MediaStore.Files.getContentUri(T("external"));
            try (Cursor cursor = getContentResolver().query(collection,
                    new String[]{MediaStore.Files.FileColumns._ID},
                    MediaStore.Files.FileColumns.DATA + T("=?"),
                    new String[]{path}, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    Uri uri = android.content.ContentUris.withAppendedId(
                            collection, cursor.getLong(0));
                    return getContentResolver().loadThumbnail(
                            uri, new android.util.Size(256, 256), null);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private void loadThumbnail(Entry e, TextView icon, ImageView thumb, View row) {
        thumb.setVisibility(View.GONE);
        thumb.setImageDrawable(null);
        icon.setVisibility(View.VISIBLE);
        if (e.isDir || e.path == null || mode != MODE_NORMAL) return;
        String name = e.name.toLowerCase(Locale.ROOT);
        boolean image = isImageName(name);
        boolean video = isVideoName(name);
        boolean apk = name.endsWith(T(".apk"));
        if (!image && !video && !apk) return;
        Object[] tag = (Object[]) row.getTag();
        tag[2] = e.path;
        Bitmap cached = thumbCache.get(e.path);
        if (cached != null) {
            thumb.setImageBitmap(cached);
            thumb.setVisibility(View.VISIBLE);
            icon.setVisibility(View.GONE);
            return;
        }
        android.graphics.drawable.Drawable cachedIcon = apkIconCache.get(e.path);
        if (cachedIcon != null) {
            thumb.setImageDrawable(cachedIcon);
            thumb.setVisibility(View.VISIBLE);
            icon.setVisibility(View.GONE);
            return;
        }
        thumbExecutor.execute(() -> {
            Bitmap bitmap = null;
            android.graphics.drawable.Drawable drawable = null;
            try {
                File file = new File(e.path);
                if (!file.isFile()) return;
                if ((image || video) && Build.VERSION.SDK_INT >= 29) {
                    bitmap = mediaStoreThumbnail(e.path);
                }
                if (bitmap == null && image) {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(e.path, bounds);
                    int sample = 1;
                    while (bounds.outWidth / (sample * 2) >= 160
                            && bounds.outHeight / (sample * 2) >= 160) {
                        sample *= 2;
                    }
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = sample;
                    bitmap = BitmapFactory.decodeFile(e.path, opts);
                } else if (bitmap == null && video) {
                    if (Build.VERSION.SDK_INT >= 29) {
                        bitmap = android.media.ThumbnailUtils.createVideoThumbnail(
                                file, new android.util.Size(192, 192), null);
                    } else {
                        bitmap = android.media.ThumbnailUtils.createVideoThumbnail(
                                e.path, android.provider.MediaStore.Video.Thumbnails.MINI_KIND);
                    }
                } else if (apk) {
                    PackageInfo info = getPackageManager()
                            .getPackageArchiveInfo(e.path, 0);
                    if (info != null && info.applicationInfo != null) {
                        info.applicationInfo.sourceDir = e.path;
                        info.applicationInfo.publicSourceDir = e.path;
                        drawable = info.applicationInfo.loadIcon(getPackageManager());
                    }
                }
            } catch (Exception ignored) {
            }
            if (bitmap != null) thumbCache.put(e.path, bitmap);
            if (drawable != null) apkIconCache.put(e.path, drawable);
            final Bitmap finalBitmap = bitmap;
            final android.graphics.drawable.Drawable finalDrawable = drawable;
            runOnUiThread(() -> {
                if (!e.path.equals(tag[2])) return; // baris sudah dipakai ulang
                if (finalBitmap != null) {
                    thumb.setImageBitmap(finalBitmap);
                    thumb.setVisibility(View.VISIBLE);
                    icon.setVisibility(View.GONE);
                } else if (finalDrawable != null) {
                    thumb.setImageDrawable(finalDrawable);
                    thumb.setVisibility(View.VISIBLE);
                    icon.setVisibility(View.GONE);
                }
            });
        });
    }

    private void showEntryMenu(Entry e) {
        List<String> options = new ArrayList<>();
        if (!e.isDir) options.add(T("Buka"));
        options.add(T("Bagikan"));
        if (!e.isDir && isTextFile(e.name) && e.size <= MAX_EDIT_BYTES) options.add(T("Lihat / edit teks"));
        options.add(T("Salin"));
        options.add(T("Potong (pindah)"));
        options.add(T("Ganti nama"));
        options.add(T("Salin Langsung Ke Tujuan"));
        options.add(T("Pindahkan ke Folder aman"));
        options.add(T("Info"));
        if (e.path != null) {
            options.add(isFavorite(e.path) ? T("Hapus dari Favorit") : T("Tambah ke Favorit"));
        }
        options.add(T("Hapus"));
        new AlertDialog.Builder(this)
                .setTitle((e.isDir ? T("📁 ") : T("📄 ")) + e.name)
                .setItems(options.toArray(new String[0]), (d, which) -> {
                    String choice = options.get(which);
                    String key = Lang.key(choice);
                    // Aksi yang mengubah file menutup mode pilih dulu;
                    // Buka/Info/Bagikan tidak mengubah daftar.
                    if (!key.equals("Buka") && !key.equals("Info")
                            && !key.equals("Bagikan")) {
                        exitSelection();
                    }
                    switch (key) {
                        case "Buka": openEntry(e); break;
                        case "Bagikan": shareEntry(e); break;
                        case "Lihat / edit teks": editTextFile(e); break;
                        case "Salin": setClipboard(e, false); break;
                        case "Potong (pindah)": setClipboard(e, true); break;
                        case "Ganti nama": renameDialog(e); break;
                        case "Salin Langsung Ke Tujuan": copyDirectToDestination(e); break;
                        case "Pindahkan ke Folder aman": moveEntryToSafe(e); break;
                        case "Info": showInfo(e); break;
                        case "Tambah ke Favorit": setFavorite(e.path, true); break;
                        case "Hapus dari Favorit": setFavorite(e.path, false); break;
                        case "Hapus": deleteDialog(e); break;
                    }
                })
                .show();
    }

    private void setClipboard(Entry e, boolean cut) {
        setClipboard(e, cut, false);
    }

    private void setClipboard(Entry e, boolean cut, boolean quiet) {
        clipPaths.clear();
        clipNames.clear();
        clipDirs.clear();
        clipSizes.clear();
        clipSafUris.clear();
        clipNames.add(e.name);
        clipDirs.add(e.isDir);
        clipSizes.add(e.size);
        if (mode == MODE_SAF) clipSafUris.add(e.uri);
        else clipPaths.add(e.path);
        clipName = e.name;
        clipIsDir = e.isDir;
        clipCut = cut;
        clipMode = mode;
        clipPath = mode == MODE_SAF ? null : e.path;
        clipSafUri = mode == MODE_SAF ? e.uri : null;
        clipSafTreeUri = mode == MODE_SAF ? safTreeUri : null;
        updateStatus();
        if (!quiet) {
            toast((cut ? T("Dipotong: ") : T("Disalin: ")) + e.name
                    + T(". Pindah ke folder tujuan lalu tekan tombol + > Tempel."));
        }
    }

    private String uniqueName(String name) {
        boolean exists = false;
        for (Entry e : allEntries) if (e.name.equals(name)) exists = true;
        if (!exists) return name;
        String base = name;
        String ext = T("");
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int i = 1; i < 1000; i++) {
            String candidate = base + T(" (") + i + T(")") + ext;
            boolean taken = false;
            for (Entry e : allEntries) if (e.name.equals(candidate)) taken = true;
            if (!taken) return candidate;
        }
        return name;
    }

    private long clipTotalBytes() {
        long total = 0;
        for (Long size : clipSizes) if (size != null) total += size;
        return total;
    }

    /** Pilihan salin di background untuk file besar. Mengembalikan true
     *  bila dialog ditampilkan (proses menunggu pilihan pengguna). */
    private boolean offerBackgroundCopy(long totalBytes, List<String> srcs,
                                        List<String> dests, boolean privileged,
                                        String label, Runnable normalPaste) {
        if (totalBytes < BIG_COPY_BYTES) return false;
        if (privileged && !AdbShell.isConnected()) return false;
        new AlertDialog.Builder(this)
                .setTitle(T("Salin di Background?"))
                .setMessage(T("File ini besar (") + formatBytes(totalBytes)
                        + T("). Salin di background agar Anda bisa melakukan hal lain ")
                        + T("selama proses berjalan? Progres tampil di notifikasi ")
                        + T("dan bisa dibatalkan."))
                .setPositiveButton(T("Salin di Background"), (d, w) -> {
                    if (Build.VERSION.SDK_INT >= 33
                            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                                    != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{
                                Manifest.permission.POST_NOTIFICATIONS}, 3);
                    }
                    CopyService.start(this, srcs, dests, totalBytes, privileged, label);
                    clearClipboard();
                    updateCopyDestBar();
                    toast(T("Menyalin di background. Progres ada di notifikasi."));
                })
                .setNeutralButton(T("Salin Biasa"), (d, w) -> normalPaste.run())
                .setNegativeButton(T("Batal"), null)
                .show();
        return true;
    }

    private void pasteClipboard() {
        if (clipName == null) return;
        if (clipNames.size() > 1) {
            pasteClipboardMulti();
            return;
        }
        final String name = uniqueName(clipName);
        final boolean cut = clipCut;
        if (clipSafUri != null) {
            final Uri src = clipSafUri;
            final Uri srcTree = clipSafTreeUri;
            if (mode == MODE_SAF) {
                final Uri destParent = safDocUri;
                runOp(T("Ditempel: ") + name, () -> {
                    boolean ok = copySafToSaf(srcTree, src, clipName, clipIsDir, destParent);
                    if (ok && cut) DocumentsContract.deleteDocument(getContentResolver(), src);
                    if (ok) clearClipboard();
                    return ok;
                });
            } else if (mode == MODE_NORMAL) {
                final File dest = new File(currentPath, name);
                runOp(T("Ditempel: ") + name, () -> {
                    boolean ok = copySafToFile(srcTree, src, clipIsDir, dest);
                    if (ok && cut) DocumentsContract.deleteDocument(getContentResolver(), src);
                    if (ok) clearClipboard();
                    return ok;
                });
            } else {
                toast(T("Dari Izin Folder, tempel dulu ke folder umum (mode Biasa), ")
                        + T("lalu salin lagi ke folder terbatas lewat Shizuku."));
            }
            return;
        }
        final String srcPath = clipPath;
        if (mode == MODE_SAF) {
            final Uri destParent = safDocUri;
            runOp(T("Ditempel: ") + name, () -> {
                boolean ok = copyFileToSaf(new File(srcPath), destParent);
                if (ok && cut) ok = deleteRecFile(new File(srcPath));
                if (ok) clearClipboard();
                return ok;
            });
            return;
        }
        if (clipIsDir && (currentPath.equals(srcPath)
                || currentPath.startsWith(srcPath + T("/")))) {
            toast(T("Folder tidak bisa ditempel ke dalam dirinya sendiri."));
            return;
        }
        if (cut && currentPath.equals(new File(srcPath).getParent())) {
            toast(T("Sudah berada di folder ini."));
            clearClipboard();
            updateStatus();
            return;
        }
        final String destPath = joinPath(currentPath, name);
        final boolean useService = isPrivilegedMode()
                || clipMode == MODE_SHIZUKU || clipMode == MODE_ADB;
        if (!cut && offerBackgroundCopy(clipTotalBytes(),
                java.util.Collections.singletonList(srcPath),
                java.util.Collections.singletonList(destPath),
                useService, name,
                () -> pastePathNormal(name, srcPath, destPath, useService, false))) {
            return;
        }
        pastePathNormal(name, srcPath, destPath, useService, cut);
    }

    private void pastePathNormal(String name, String srcPath, String destPath,
                                 boolean useService, boolean cut) {
        runOp(T("Ditempel: ") + name, () -> {
            boolean ok;
            if (useService) {
                ok = cut ? privMove(srcPath, destPath) : privCopy(srcPath, destPath);
            } else {
                ok = copyRecFile(new File(srcPath), new File(destPath));
                if (ok && cut) ok = deleteRecFile(new File(srcPath));
            }
            if (ok) clearClipboard();
            return ok;
        });
    }

    private void pasteClipboardMulti() {
        final List<String> names = new ArrayList<>(clipNames);
        final List<String> paths = new ArrayList<>(clipPaths);
        final List<Boolean> dirs = new ArrayList<>(clipDirs);
        final List<Uri> safUris = new ArrayList<>(clipSafUris);
        final Uri srcTree = clipSafTreeUri;
        final boolean cut = clipCut;
        final int srcMode = clipMode;
        if (!safUris.isEmpty() && isPrivilegedMode()) {
            toast(T("Dari Izin Folder, tempel dulu ke folder umum, ")
                    + T("lalu salin lagi ke folder terbatas."));
            return;
        }
        if (!cut && safUris.isEmpty() && mode != MODE_SAF) {
            boolean privileged = isPrivilegedMode()
                    || srcMode == MODE_ADB || srcMode == MODE_SHIZUKU;
            List<String> dests = new ArrayList<>();
            java.util.Set<String> usedNames = new java.util.HashSet<>();
            for (Entry e : allEntries) usedNames.add(e.name);
            boolean skipSelf = false;
            for (int i = 0; i < names.size(); i++) {
                String unique = names.get(i);
                int dot = unique.lastIndexOf('.');
                String baseName = dot > 0 && !dirs.get(i) ? unique.substring(0, dot) : unique;
                String ext = dot > 0 && !dirs.get(i) ? unique.substring(dot) : T("");
                int n = 1;
                while (usedNames.contains(unique)) {
                    unique = baseName + T(" (") + n++ + T(")") + ext;
                }
                usedNames.add(unique);
                if (dirs.get(i) && (currentPath.equals(paths.get(i))
                        || currentPath.startsWith(paths.get(i) + T("/")))) {
                    skipSelf = true;
                }
                dests.add(joinPath(currentPath, unique));
            }
            if (!skipSelf && offerBackgroundCopy(clipTotalBytes(),
                    new ArrayList<>(paths), dests, privileged,
                    names.size() + T(" file"),
                    () -> pasteClipboardMultiNormal(names, paths, dirs, safUris,
                            srcTree, cut, srcMode))) {
                return;
            }
        }
        pasteClipboardMultiNormal(names, paths, dirs, safUris, srcTree, cut, srcMode);
    }

    private void pasteClipboardMultiNormal(List<String> names, List<String> paths,
                                           List<Boolean> dirs, List<Uri> safUris,
                                           Uri srcTree, boolean cut, int srcMode) {
        runOp(names.size() + T(" file ditempel"), () -> {
            java.util.Set<String> used = new java.util.HashSet<>();
            for (Entry e : allEntries) used.add(e.name);
            int done = 0;
            for (int i = 0; i < names.size(); i++) {
                String name = names.get(i);
                String unique = name;
                int dot = name.lastIndexOf('.');
                String base = dot > 0 && !dirs.get(i) ? name.substring(0, dot) : name;
                String ext = dot > 0 && !dirs.get(i) ? name.substring(dot) : T("");
                int n = 1;
                while (used.contains(unique)) unique = base + T(" (") + n++ + T(")") + ext;
                used.add(unique);
                boolean ok = false;
                if (!safUris.isEmpty()) {
                    if (mode == MODE_SAF) {
                        ok = copySafToSaf(srcTree, safUris.get(i), unique,
                                dirs.get(i), safDocUri);
                    } else {
                        ok = copySafToFile(srcTree, safUris.get(i), dirs.get(i),
                                new File(currentPath, unique));
                    }
                    if (ok && cut) {
                        DocumentsContract.deleteDocument(
                                getContentResolver(), safUris.get(i));
                    }
                } else if (mode == MODE_SAF) {
                    ok = copyFileToSaf(new File(paths.get(i)), safDocUri);
                    if (ok && cut) ok = deleteRecFile(new File(paths.get(i)));
                } else {
                    String src = paths.get(i);
                    if (dirs.get(i) && (currentPath.equals(src)
                            || currentPath.startsWith(src + T("/")))) {
                        continue;
                    }
                    String dest = joinPath(currentPath, unique);
                    boolean useService = isPrivilegedMode()
                            || srcMode == MODE_ADB || srcMode == MODE_SHIZUKU;
                    if (useService) {
                        ok = cut ? privMove(src, dest) : privCopy(src, dest);
                    } else {
                        ok = copyRecFile(new File(src), new File(dest));
                        if (ok && cut) ok = deleteRecFile(new File(src));
                    }
                }
                if (ok) done++;
            }
            if (done > 0) clearClipboard();
            return done == names.size();
        });
    }

    private void clearClipboard() {
        clipPaths.clear();
        clipNames.clear();
        clipDirs.clear();
        clipSizes.clear();
        clipSafUris.clear();
        clipPath = null;
        clipSafUri = null;
        clipSafTreeUri = null;
        clipName = null;
        clipCut = false;
        clipMode = -1;
        copyDirectMode = false;
        runOnUiThread(this::updateCopyDestBar);
    }

    private void inputDialog(String title, String hint, String prefill,
                             java.util.function.Consumer<String> onOk) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);
        if (prefill != null) {
            input.setText(prefill);
            input.setSelection(prefill.length());
        }
        int pad = dp(20);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(pad, dp(8), pad, 0);
        wrap.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton(T("OK"), (d, w) -> {
                    String value = input.getText().toString().trim();
                    if (value.isEmpty() || value.contains(T("/")) || value.equals(T("."))
                            || value.equals(T(".."))) {
                        toast(T("Nama tidak valid."));
                        return;
                    }
                    onOk.accept(value);
                })
                .setNegativeButton(T("Batal"), null)
                .show();
    }

    private boolean nameExists(String name) {
        for (Entry e : allEntries) if (e.name.equals(name)) return true;
        return false;
    }

    private void createFolderDialog() {
        inputDialog(T("Buat folder baru"), T("Nama folder"), null, name -> {
            if (nameExists(name)) {
                toast(T("Nama sudah dipakai: ") + name);
                return;
            }
            if (mode == MODE_SAF) {
                final Uri parent = safDocUri;
                runOp(T("Folder dibuat: ") + name, () ->
                        DocumentsContract.createDocument(getContentResolver(), parent,
                                DocumentsContract.Document.MIME_TYPE_DIR, name) != null);
            } else if (isPrivilegedMode()) {
                final String target = joinPath(currentPath, name);
                runOp(T("Folder dibuat: ") + name, () -> privMkdir(target));
            } else {
                final File target = new File(currentPath, name);
                runOp(T("Folder dibuat: ") + name, () -> target.mkdirs());
            }
        });
    }

    private void createFileDialog() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        wrap.setPadding(pad, dp(8), pad, 0);
        EditText nameInput = new EditText(this);
        nameInput.setHint(T("Nama file, mis. catatan.txt"));
        nameInput.setSingleLine(true);
        EditText contentInput = new EditText(this);
        contentInput.setHint(T("Isi file (boleh kosong)"));
        contentInput.setMinLines(3);
        contentInput.setGravity(Gravity.TOP);
        wrap.addView(nameInput);
        wrap.addView(contentInput);
        new AlertDialog.Builder(this)
                .setTitle(T("Buat file baru"))
                .setView(wrap)
                .setPositiveButton(T("Buat"), (d, w) -> {
                    String name = nameInput.getText().toString().trim();
                    String content = contentInput.getText().toString();
                    if (name.isEmpty() || name.contains(T("/")) || name.equals(T("."))
                            || name.equals(T(".."))) {
                        toast(T("Nama file tidak valid."));
                        return;
                    }
                    if (nameExists(name)) {
                        toast(T("Nama sudah dipakai: ") + name);
                        return;
                    }
                    if (mode == MODE_SAF) {
                        final Uri parent = safDocUri;
                        runOp(T("File dibuat: ") + name, () -> {
                            Uri doc = DocumentsContract.createDocument(
                                    getContentResolver(), parent, mimeOf(name), name);
                            if (doc == null) return false;
                            if (!content.isEmpty()) {
                                try (OutputStream out = getContentResolver()
                                        .openOutputStream(doc, T("wt"))) {
                                    if (out == null) return false;
                                    out.write(content.getBytes(StandardCharsets.UTF_8));
                                }
                            }
                            return true;
                        });
                    } else if (isPrivilegedMode()) {
                        final String target = joinPath(currentPath, name);
                        runOp(T("File dibuat: ") + name, () -> privCreateFile(target, content));
                    } else {
                        final File target = new File(currentPath, name);
                        runOp(T("File dibuat: ") + name, () -> {
                            try (OutputStream out = new FileOutputStream(target)) {
                                out.write(content.getBytes(StandardCharsets.UTF_8));
                            }
                            return true;
                        });
                    }
                })
                .setNegativeButton(T("Batal"), null)
                .show();
    }

    private void renameDialog(Entry e) {
        inputDialog(T("Ganti nama"), T("Nama baru"), e.name, newName -> {
            if (newName.equals(e.name)) return;
            if (nameExists(newName)) {
                toast(T("Nama sudah dipakai: ") + newName);
                return;
            }
            if (mode == MODE_SAF) {
                runOp(T("Nama diganti: ") + newName, () ->
                        DocumentsContract.renameDocument(
                                getContentResolver(), e.uri, newName) != null);
            } else if (isPrivilegedMode()) {
                String parent = new File(e.path).getParent();
                String target = joinPath(parent == null ? T("/") : parent, newName);
                runOp(T("Nama diganti: ") + newName, () -> privRename(e.path, target));
            } else {
                File target = new File(new File(e.path).getParentFile(), newName);
                runOp(T("Nama diganti: ") + newName, () ->
                        !target.exists() && new File(e.path).renameTo(target));
            }
        });
    }

    private void deleteDialog(Entry e) {
        if (e.path != null && AdbShell.isProtectedRoot(e.path)) {
            toast(T("Folder ini dilindungi dan tidak bisa dihapus."));
            return;
        }
        final boolean toTrash = mode == MODE_NORMAL && e.path != null;
        new AlertDialog.Builder(this)
                .setTitle(T("Hapus ") + (e.isDir ? T("folder") : T("file")) + T("?"))
                .setMessage(e.name + (toTrash
                        ? T("\n\nDipindah ke Sampah") + (e.isDir ? T(" beserta semua isinya") : T(""))
                                + T(". Bisa dipulihkan lewat Pengaturan > Sampah.")
                        : T("\n\nPERINGATAN: di mode ini penghapusan bersifat PERMANEN")
                                + (e.isDir ? T(", semua isi di dalamnya ikut terhapus,") : T(""))
                                + T(" dan tidak bisa dikembalikan (tidak masuk Sampah).")))
                .setPositiveButton(T("Hapus"), (d, w) -> {
                    if (mode == MODE_SAF) {
                        runOp(T("Terhapus: ") + e.name, () ->
                                DocumentsContract.deleteDocument(getContentResolver(), e.uri));
                    } else if (isPrivilegedMode()) {
                        runOp(T("Terhapus: ") + e.name, () -> privDelete(e.path));
                    } else {
                        runOp(T("Masuk Sampah: ") + e.name, () -> moveToTrash(new File(e.path)));
                    }
                })
                .setNegativeButton(T("Batal"), null)
                .show();
    }

    /** "Salin Langsung Ke Tujuan": file dimasukkan ke clipboard salin,
     *  pengguna dikembalikan ke halaman utama untuk memilih folder
     *  tujuan sendiri, lalu menekan tombol "Salin Disini" di bawah. */
    private void copyDirectToDestination(Entry e) {
        setClipboard(e, false, true);
        copyDirectMode = true;
        showHome();
        updateCopyDestBar();
        toast(T("Pilih folder tujuan, lalu tekan Salin Disini di bawah."));
    }

    /** Bilah bawah selama memilih tujuan salin: nama file, tombol
     *  besar "Salin Disini", dan Batal. */
    private View buildCopyDestBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(cSelBg());
        bar.setPadding(dp(12), dp(8), dp(12), dp(10));
        copyDestLabel = new TextView(this);
        copyDestLabel.setTextSize(13);
        copyDestLabel.setTextColor(isDarkTheme() ? 0xFF7FE3B8 : 0xFF0B5C3F);
        copyDestLabel.setSingleLine(true);
        copyDestLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(copyDestLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button cancel = makeButton(T("Batal"), v -> {
            copyDirectMode = false;
            clearClipboard();
            updateCopyDestBar();
            toast(T("Penyalinan dibatalkan."));
        });
        bar.addView(cancel);
        Button here = new Button(this);
        here.setText(T("Salin Disini"));
        here.setAllCaps(false);
        here.setTextSize(16);
        here.setTextColor(Color.WHITE);
        GradientDrawable hereBg = new GradientDrawable();
        hereBg.setColor(0xFF0B8A5F);
        hereBg.setCornerRadius(dp(12));
        here.setBackground(hereBg);
        here.setPadding(dp(22), dp(12), dp(22), dp(12));
        here.setOnClickListener(v -> copyHere());
        LinearLayout.LayoutParams hereLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hereLp.setMargins(dp(8), 0, 0, 0);
        bar.addView(here, hereLp);
        return bar;
    }

    private void updateCopyDestBar() {
        if (copyDestBar == null) return;
        boolean show = copyDirectMode && clipName != null
                && !settingsVisible && !selectionMode;
        copyDestBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show && copyDestLabel != null) {
            copyDestLabel.setText(T("Menyalin: ") + clipName);
        }
    }

    private void copyHere() {
        if (clipName == null) {
            copyDirectMode = false;
            updateCopyDestBar();
            return;
        }
        if (homeVisible || virtualTitle != null) {
            toast(T("Buka folder tujuan dulu, lalu tekan Salin Disini."));
            return;
        }
        // Keberhasilan mengosongkan clipboard (clearClipboard) dan
        // bilah ini ikut hilang; kegagalan membiarkannya agar bisa
        // dicoba di folder lain.
        pasteClipboard();
    }

    private void showInfo(Entry e) {
        String location = mode == MODE_SAF ? displayPath() + T(" / ") + e.name : e.path;
        new AlertDialog.Builder(this)
                .setTitle(e.name)
                .setMessage(T("Jenis: ") + (e.isDir ? T("Folder") : T("File"))
                        + T("\nUkuran: ") + (e.isDir ? T("-") : formatSize(e.size)
                                + T(" (") + e.size + T(" byte)"))
                        + T("\nDiubah: ") + (e.modified > 0 ? DATE_FORMAT.format(new Date(e.modified)) : T("-"))
                        + T("\nLokasi: ") + location
                        + T("\nMode akses: ") + (mode == MODE_ADB ? T("ADB Langsung (tanpa Shizuku/root)")
                                : mode == MODE_SHIZUKU ? T("Shizuku (tanpa root)")
                                : mode == MODE_SAF ? T("Izin Folder (SAF)") : T("Biasa")))
                .setPositiveButton(T("Tutup"), null)
                .show();
    }

    private boolean isTextFile(String name) {
        String n = name.toLowerCase();
        String[] exts = {T(".txt"), T(".md"), T(".json"), T(".xml"), T(".csv"), T(".log"), T(".ini"),
                T(".cfg"), T(".conf"), T(".properties"), T(".java"), T(".kt"), T(".py"), T(".js"),
                T(".html"), T(".css"), T(".sh"), T(".srt"), T(".ass"), T(".vtt"), T(".yaml"), T(".yml"),
                T(".toml"), T(".gradle"), T(".tab"), T(".lang")};
        for (String ext : exts) if (n.endsWith(ext)) return true;
        return false;
    }

    private String mimeOf(String name) {
        String ext = T("");
        if (name != null) {
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && dot < name.length() - 1) {
                ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
            }
        }
        switch (ext) {
            case "apk": return T("application/vnd.android.package-archive");
            case "zip": return T("application/zip");
            case "rar": return T("application/x-rar-compressed");
            case "7z": return T("application/x-7z-compressed");
            case "pdf": return T("application/pdf");
            case "mp4": return T("video/mp4");
            case "mp3": return T("audio/mpeg");
            case "jpg": case "jpeg": return T("image/jpeg");
            case "png": return T("image/png");
            case "txt": case "log": return T("text/plain");
            default:
                String mime = ext.isEmpty() ? null : MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(ext);
                return mime == null ? T("application/octet-stream") : mime;
        }
    }

    private void editTextFile(Entry e) {
        new Thread(() -> {
            byte[] data = null;
            try {
                if (mode == MODE_SAF) {
                    data = readAll(getContentResolver().openInputStream(e.uri));
                } else if (isPrivilegedMode()) {
                    data = privRead(e.path);
                } else {
                    data = readAll(new FileInputStream(new File(e.path)));
                }
            } catch (Exception ignored) {
            }
            final byte[] finalData = data;
            runOnUiThread(() -> {
                if (finalData == null) {
                    toast(T("File tidak bisa dibaca (terlalu besar atau dilindungi)."));
                    return;
                }
                EditText editor = new EditText(this);
                editor.setText(new String(finalData, StandardCharsets.UTF_8));
                editor.setTypeface(Typeface.MONOSPACE);
                editor.setTextSize(13);
                editor.setGravity(Gravity.TOP);
                editor.setMinLines(12);
                ScrollView scroll = new ScrollView(this);
                int pad = dp(16);
                scroll.setPadding(pad, dp(8), pad, 0);
                scroll.addView(editor);
                new AlertDialog.Builder(this)
                        .setTitle(e.name)
                        .setView(scroll)
                        .setPositiveButton(T("Simpan"), (d, w) -> {
                            byte[] bytes = editor.getText().toString()
                                    .getBytes(StandardCharsets.UTF_8);
                            runOp(T("Tersimpan: ") + e.name, () -> {
                                if (mode == MODE_SAF) {
                                    try (OutputStream out = getContentResolver()
                                            .openOutputStream(e.uri, T("wt"))) {
                                        if (out == null) return false;
                                        out.write(bytes);
                                    }
                                    return true;
                                }
                                if (isPrivilegedMode()) {
                                    return privWrite(e.path, bytes);
                                }
                                try (OutputStream out = new FileOutputStream(new File(e.path))) {
                                    out.write(bytes);
                                }
                                return true;
                            });
                        })
                        .setNegativeButton(T("Tutup"), null)
                        .show();
            });
        }).start();
    }

    private byte[] readAll(InputStream in) throws IOException {
        if (in == null) return null;
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = input.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_EDIT_BYTES) return null;
            }
            return out.toByteArray();
        }
    }

    private void openEntry(Entry e) {
        if (mode == MODE_SAF) {
            launchView(e.uri, mimeOf(e.name));
            return;
        }
        if (isPrivilegedMode()) {
            // Aplikasi lain tidak bisa membaca folder terbatas, jadi salin dulu
            // ke Download/FileBebas lalu buka salinannya.
            new AlertDialog.Builder(this)
                    .setTitle(T("Buka file dari folder terbatas"))
                    .setMessage(T("Aplikasi lain tidak diizinkan Android membaca langsung ")
                            + T("dari folder ini. FileBebas akan menyalinnya ke ")
                            + T("Download/FileBebas lalu membukanya dari sana."))
                    .setPositiveButton(T("Salin & buka"), (d, w) -> new Thread(() -> {
                        File dir = new File(SDCARD + T("/Download/FileBebas"));
                        dir.mkdirs();
                        File dest = new File(dir, e.name);
                        boolean ok = false;
                        try {
                            ok = privCopy(e.path, dest.getAbsolutePath());
                        } catch (Exception ignored) {
                        }
                        final boolean finalOk = ok;
                        runOnUiThread(() -> {
                            if (finalOk) launchView(SimpleProvider.uriFor(dest), mimeOf(e.name));
                            else toast(T("Gagal menyalin file untuk dibuka."));
                        });
                    }).start())
                    .setNegativeButton(T("Batal"), null)
                    .show();
            return;
        }
        launchView(SimpleProvider.uriFor(new File(e.path)), mimeOf(e.name));
    }

    private void launchView(Uri uri, String mime) {
        if (T("application/vnd.android.package-archive").equals(mime)
                && Build.VERSION.SDK_INT >= 26
                && !getPackageManager().canRequestPackageInstalls()) {
            pendingInstallPath = SimpleProvider.pathFrom(uri);
            new AlertDialog.Builder(this)
                    .setTitle(T("Izin install aplikasi"))
                    .setMessage(T("Agar file APK bisa dibuka, Android meminta izin ")
                            + T("\"Install aplikasi tidak dikenal\" untuk FileBebas. ")
                            + T("Aktifkan izinnya, lalu kembali — APK akan langsung dibuka."))
                    .setPositiveButton(T("Aktifkan izin"), (d, w) -> {
                        try {
                            startActivity(new Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse(T("package:") + getPackageName())));
                        } catch (Exception ex) {
                            toast(T("Buka Pengaturan > Aplikasi > FileBebas > ")
                                    + T("Install aplikasi tidak dikenal."));
                        }
                    })
                    .setNegativeButton(T("Batal"), (d, w) -> pendingInstallPath = null)
                    .show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, mime);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newUri(getContentResolver(), T("file"), uri));
        try {
            startActivity(intent);
        } catch (Exception ex) {
            try {
                Intent chooser = new Intent(Intent.ACTION_VIEW);
                chooser.setDataAndType(uri, T("*/*"));
                chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                chooser.setClipData(ClipData.newUri(getContentResolver(), T("file"), uri));
                startActivity(Intent.createChooser(chooser, T("Buka dengan")));
            } catch (Exception ex2) {
                toast(T("Tidak ada aplikasi untuk membuka jenis file ini."));
            }
        }
    }

    // ------------------------------------------------- Salin antar-mode

    private boolean copyRecFile(File src, File dst) {
        try {
            if (src.isDirectory()) {
                if (!dst.exists() && !dst.mkdirs()) return false;
                File[] kids = src.listFiles();
                if (kids == null) return false;
                for (File k : kids) {
                    if (!copyRecFile(k, new File(dst, k.getName()))) return false;
                }
                return true;
            }
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (InputStream in = new FileInputStream(src);
                 OutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private boolean deleteRecFile(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) if (!deleteRecFile(k)) return false;
            }
        }
        return !f.exists() || f.delete();
    }

    private List<Entry> listSaf(Uri treeUri, Uri parentDocUri) {
        List<Entry> out = new ArrayList<>();
        String parentId = DocumentsContract.getDocumentId(parentDocUri);
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId);
        String[] cols = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED};
        try (Cursor c = getContentResolver().query(childrenUri, cols, null, null, null)) {
            if (c == null) return out;
            while (c.moveToNext()) {
                Entry e = new Entry();
                e.name = c.getString(1) == null ? T("(tanpa nama)") : c.getString(1);
                e.isDir = DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2));
                e.size = c.isNull(3) ? 0 : c.getLong(3);
                e.modified = c.isNull(4) ? 0 : c.getLong(4);
                e.uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0));
                out.add(e);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private boolean copySafToSaf(Uri treeUri, Uri srcUri, String name, boolean isDir,
                                 Uri destParent) throws Exception {
        Uri created = DocumentsContract.createDocument(getContentResolver(), destParent,
                isDir ? DocumentsContract.Document.MIME_TYPE_DIR : mimeOf(name), name);
        if (created == null) return false;
        if (isDir) {
            for (Entry child : listSaf(treeUri, srcUri)) {
                if (!copySafToSaf(treeUri, child.uri, child.name, child.isDir, created)) {
                    return false;
                }
            }
            return true;
        }
        try (InputStream in = getContentResolver().openInputStream(srcUri);
             OutputStream out = getContentResolver().openOutputStream(created, T("wt"))) {
            if (in == null || out == null) return false;
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        return true;
    }

    private boolean copySafToFile(Uri treeUri, Uri srcUri, boolean isDir, File dest)
            throws Exception {
        if (isDir) {
            if (!dest.exists() && !dest.mkdirs()) return false;
            for (Entry child : listSaf(treeUri, srcUri)) {
                if (!copySafToFile(treeUri, child.uri, child.isDir,
                        new File(dest, child.name))) return false;
            }
            return true;
        }
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (InputStream in = getContentResolver().openInputStream(srcUri);
             OutputStream out = new FileOutputStream(dest)) {
            if (in == null) return false;
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        return true;
    }

    private boolean copyFileToSaf(File src, Uri destParent) throws Exception {
        Uri created = DocumentsContract.createDocument(getContentResolver(), destParent,
                src.isDirectory() ? DocumentsContract.Document.MIME_TYPE_DIR
                        : mimeOf(src.getName()),
                src.getName());
        if (created == null) return false;
        if (src.isDirectory()) {
            File[] kids = src.listFiles();
            if (kids == null) return false;
            for (File k : kids) if (!copyFileToSaf(k, created)) return false;
            return true;
        }
        try (InputStream in = new FileInputStream(src);
             OutputStream out = getContentResolver().openOutputStream(created, T("wt"))) {
            if (out == null) return false;
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        return true;
    }

    // ------------------------------------------- Mode istimewa (ADB/Shizuku)

    private boolean isPrivilegedMode() {
        return mode == MODE_SHIZUKU || mode == MODE_ADB;
    }

    private boolean useAdb() {
        return mode == MODE_ADB || AdbShell.isConnected();
    }

    private boolean privMkdir(String path) throws Exception {
        return useAdb() ? AdbShell.mkdir(this, path)
                : fileService != null && fileService.mkdir(path);
    }

    private boolean privCreateFile(String path, String content) throws Exception {
        return useAdb() ? AdbShell.createFile(this, path, content)
                : fileService != null && fileService.createFile(path, content);
    }

    private boolean privRename(String from, String to) throws Exception {
        return useAdb() ? AdbShell.rename(this, from, to)
                : fileService != null && fileService.rename(from, to);
    }

    private boolean privDelete(String path) throws Exception {
        return useAdb() ? AdbShell.deletePath(this, path)
                : fileService != null && fileService.deletePath(path);
    }

    private boolean privCopy(String from, String to) throws Exception {
        return useAdb() ? AdbShell.copyPath(this, from, to)
                : fileService != null && fileService.copyPath(from, to);
    }

    private boolean privMove(String from, String to) throws Exception {
        return useAdb() ? AdbShell.movePath(this, from, to)
                : fileService != null && fileService.movePath(from, to);
    }

    private byte[] privRead(String path) throws Exception {
        return useAdb() ? AdbShell.readBytes(this, path, MAX_EDIT_BYTES)
                : fileService == null ? null : fileService.readFile(path, MAX_EDIT_BYTES);
    }

    private boolean privWrite(String path, byte[] data) throws Exception {
        return useAdb() ? AdbShell.writeBytes(this, path, data)
                : fileService != null && fileService.writeFile(path, data);
    }

    // -------------------------------------------------------- ADB Langsung

    private void adbButton(String targetPath) {
        if (AdbShell.isConnected()) {
            mode = MODE_ADB;
            currentPath = targetPath;
            loadCurrent();
            return;
        }
        String[] options = {
                T("Hubungkan (sudah pernah pairing)"),
                T("Pairing lewat notifikasi (disarankan)"),
                T("Pairing manual (port + kode)"),
                T("Hubungkan manual (port)"),
                T("Panduan")};
        optionsDialog(T("ADB Langsung — tanpa Shizuku"),
                T("FileBebas berpasangan langsung dengan Wireless Debugging ")
                        + T("HP ini. Tidak perlu install Shizuku, tidak perlu komputer, ")
                        + T("tidak perlu root.\n\n")
                        + T("Syarat dari Android (tidak bisa di-bypass aplikasi mana pun): ")
                        + T("Wi-Fi tersambung ke jaringan (internet tidak wajib), ")
                        + T("Wireless Debugging dinyalakan di Opsi Pengembang, dan kode ")
                        + T("pairing 6 digit dimasukkan sekali. Setelah itu koneksi diingat."),
                options, which -> {
                    switch (which) {
                        case 0: connectAdb(targetPath); break;
                        case 1: startPairingNotification(); break;
                        case 2: manualPairingDialog(targetPath); break;
                        case 3: manualConnectDialog(targetPath); break;
                        default: showGuide(); break;
                    }
                });
    }

    private void connectAdb(String targetPath) {
        toast(T("Menghubungkan ke Wireless Debugging…"));
        new Thread(() -> {
            String error = null;
            boolean needPairing = false;
            try {
                if (!AdbShell.autoConnect(this)) {
                    error = T("Wireless Debugging tidak ditemukan. Pastikan Wi-Fi menyala ")
                            + T("dan Wireless Debugging aktif di Opsi Pengembang.");
                }
            } catch (AdbShell.PairingRequired e) {
                needPairing = true;
            } catch (Throwable t) {
                error = T("Gagal menghubungkan: ") + t.getMessage();
            }
            final String finalError = error;
            final boolean finalNeedPairing = needPairing;
            runOnUiThread(() -> {
                if (AdbShell.isConnected()) {
                    mode = MODE_ADB;
                    currentPath = targetPath;
                    toast(T("ADB Langsung aktif (tanpa Shizuku)."));
                    loadCurrent();
                } else if (finalNeedPairing) {
                    toast(T("Belum pairing. Ikuti pairing lewat notifikasi, sekali saja."));
                    startPairingNotification();
                } else {
                    toast(finalError == null ? T("Gagal menghubungkan.") : finalError);
                }
            });
        }).start();
    }

    private void startPairingNotification() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3);
            toast(T("Izinkan notifikasi dulu, lalu tekan ADB Langsung lagi. ")
                    + T("Kode pairing dimasukkan lewat notifikasi."));
            return;
        }
        if (!isWifiConnected()) {
            toast(T("Wi-Fi belum tersambung ke jaringan. Wireless Debugging butuh ")
                    + T("Wi-Fi tersambung (boleh hotspot HP lain, internet tidak wajib). ")
                    + T("Sambungkan Wi-Fi dulu, lalu ulangi."));
        }
        PairingReceiver.showPairingNotification(this);
        openWirelessDebuggingSettings();
        toast(T("Nyalakan Wireless Debugging, ketuk \"Pasangkan perangkat dengan kode ")
                + T("pemasangan\", lalu tarik panel notifikasi dan masukkan kode 6 digit ")
                + T("di notifikasi FileBebas. Jangan tutup dialog kodenya."));
    }

    private boolean isWifiConnected() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.Network network = cm.getActiveNetwork();
            if (network == null) return false;
            android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            return caps != null && caps.hasTransport(
                    android.net.NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Exception e) {
            return true; // jangan halangi bila pemeriksaan gagal
        }
    }

    private void openWirelessDebuggingSettings() {
        String[] actions = {
                T("android.settings.WIRELESS_DEBUGGING_SETTINGS"),
                Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS};
        for (String action : actions) {
            try {
                startActivity(new Intent(action));
                return;
            } catch (Exception ignored) {
            }
        }
        toast(T("Buka Pengaturan > Sistem > Opsi pengembang > Wireless debugging."));
    }

    private void manualPairingDialog(String targetPath) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        wrap.setPadding(pad, dp(8), pad, 0);
        TextView info = new TextView(this);
        info.setText(T("Pakai layar belah: dialog kode di Pengaturan di atas, ")
                + T("FileBebas di bawah. Isi port pairing (angka setelah titik dua ")
                + T("di alamat IP pada dialog) dan kode 6 digitnya."));
        EditText portInput = new EditText(this);
        portInput.setHint(T("Port pairing, mis. 37123"));
        portInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        EditText codeInput = new EditText(this);
        codeInput.setHint(T("Kode pairing 6 digit"));
        codeInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        wrap.addView(info);
        wrap.addView(portInput);
        wrap.addView(codeInput);
        new AlertDialog.Builder(this)
                .setTitle(T("Pairing manual"))
                .setView(wrap)
                .setPositiveButton(T("Pairing"), (d, w) -> {
                    int port = parsePort(portInput.getText().toString());
                    String code = codeInput.getText().toString().trim();
                    if (port <= 0 || code.length() < 6) {
                        toast(T("Port dan kode 6 digit harus diisi."));
                        return;
                    }
                    toast(T("Sedang pairing…"));
                    new Thread(() -> {
                        String error = null;
                        try {
                            if (!AdbShell.pair(this, port, code)) {
                                error = T("Pairing ditolak. Periksa port & kodenya.");
                            } else {
                                try {
                                    AdbShell.autoConnect(this);
                                } catch (Exception ignored) {
                                }
                            }
                        } catch (Throwable t) {
                            error = T("Pairing gagal: ") + t.getMessage();
                        }
                        final String finalError = error;
                        runOnUiThread(() -> {
                            if (AdbShell.isConnected()) {
                                mode = MODE_ADB;
                                currentPath = targetPath;
                                toast(T("Pairing berhasil, ADB Langsung aktif."));
                                loadCurrent();
                            } else if (finalError != null) {
                                toast(finalError);
                            } else {
                                toast(T("Pairing tersimpan. Tekan ADB Langsung > Hubungkan."));
                            }
                        });
                    }).start();
                })
                .setNegativeButton(T("Batal"), null)
                .show();
    }

    private void manualConnectDialog(String targetPath) {
        inputDialog(T("Hubungkan manual"),
                T("Port koneksi (di halaman Wireless Debugging, setelah titik dua)"),
                null, value -> {
                    int port = parsePort(value);
                    if (port <= 0) {
                        toast(T("Port tidak valid."));
                        return;
                    }
                    toast(T("Menghubungkan…"));
                    new Thread(() -> {
                        String error = null;
                        try {
                            if (!AdbShell.connectPort(this, port)) {
                                error = T("Tidak bisa terhubung ke port ") + port + T(".");
                            }
                        } catch (AdbShell.PairingRequired e) {
                            error = T("Belum pairing. Pairing dulu lewat notifikasi.");
                        } catch (Throwable t) {
                            error = T("Gagal: ") + t.getMessage();
                        }
                        final String finalError = error;
                        runOnUiThread(() -> {
                            if (AdbShell.isConnected()) {
                                mode = MODE_ADB;
                                currentPath = targetPath;
                                toast(T("ADB Langsung aktif."));
                                loadCurrent();
                            } else {
                                toast(finalError == null ? T("Gagal menghubungkan.") : finalError);
                            }
                        });
                    }).start();
                });
    }

    private int parsePort(String text) {
        try {
            int port = Integer.parseInt(text.trim());
            return port > 0 && port < 65536 ? port : -1;
        } catch (Exception e) {
            return -1;
        }
    }


    // ------------------------------------------------- Pembaruan dalam aplikasi

    private String currentVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return T("?");
        }
    }

    private int currentVersionCode() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28
                    ? (int) info.getLongVersionCode() : info.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private static final String DEFAULT_UPDATE_URL =
            T("https://raw.githubusercontent.com/dumyryzen203/File-Manager-Android/main/update.json");

    private String updateUrl() {
        String saved = getSharedPreferences(T("filebebas"), MODE_PRIVATE)
                .getString(T("update_url"), T(""));
        return saved == null || saved.isEmpty() ? DEFAULT_UPDATE_URL : saved;
    }

    private void maybeAutoCheckUpdate() {
        String url = updateUrl();
        if (url == null || url.isEmpty()) return;
        long last = getSharedPreferences(T("filebebas"), MODE_PRIVATE)
                .getLong(T("update_last_check"), 0);
        if (System.currentTimeMillis() - last < 24L * 3600 * 1000) return;
        checkForUpdate(false);
    }

    private void checkForUpdate(boolean manual) {
        String url = updateUrl();
        if (url == null || url.isEmpty()) {
            if (manual) showUpdateUrlDialog();
            return;
        }
        if (manual) toast(T("Memeriksa pembaruan…"));
        getSharedPreferences(T("filebebas"), MODE_PRIVATE).edit()
                .putLong(T("update_last_check"), System.currentTimeMillis()).apply();
        new Thread(() -> {
            try {
                String json = httpGetText(url);
                JSONObject obj = new JSONObject(json);
                int remoteCode = obj.optInt(T("versionCode"), 0);
                String remoteName = obj.optString(T("versionName"), T("?"));
                String apkUrl = obj.optString(T("apkUrl"), T(""));
                java.util.List<String> apkParts = new ArrayList<>();
                org.json.JSONArray partsArray = obj.optJSONArray(T("apkParts"));
                if (partsArray != null) {
                    for (int i = 0; i < partsArray.length(); i++) {
                        apkParts.add(partsArray.optString(i, T("")));
                    }
                }
                String sha256 = obj.optString(T("sha256"), T(""));
                String notes = obj.optString(T("notes"), T(""));
                String encoding = obj.optString(T("encoding"), T(""));
                long downloadBytes = obj.optLong(T("downloadBytes"), 0);
                // Patch delta (mulai 1.4.14): hanya untuk versi terpasang
                // yang persis sama dengan fromVersionCode. Versi lama
                // mengabaikan field ini dan mengunduh utuh seperti biasa.
                java.util.List<String> patchParts = new ArrayList<>();
                long patchBytes = 0;
                String patchSha256 = T("");
                JSONObject delta = obj.optJSONObject(T("delta"));
                if (delta != null
                        && delta.optInt(T("fromVersionCode"), -1) == currentVersionCode()) {
                    org.json.JSONArray patchArray = delta.optJSONArray(T("patchParts"));
                    if (patchArray != null) {
                        for (int i = 0; i < patchArray.length(); i++) {
                            patchParts.add(patchArray.optString(i, T("")));
                        }
                    }
                    patchBytes = delta.optLong(T("patchDownloadBytes"), 0);
                    patchSha256 = delta.optString(T("patchSha256"), T(""));
                }
                boolean useDelta = !patchParts.isEmpty() && patchBytes > 0
                        && patchSha256.length() == 64
                        && (downloadBytes <= 0 || patchBytes < downloadBytes);
                long shownBytes = useDelta ? patchBytes : downloadBytes;
                final java.util.List<String> finalPatchParts = patchParts;
                final String finalPatchSha256 = patchSha256;
                final boolean finalUseDelta = useDelta;
                runOnUiThread(() -> {
                    if (remoteCode > currentVersionCode() && (!apkUrl.isEmpty() || !apkParts.isEmpty())) {
                        new AlertDialog.Builder(this)
                                .setTitle(T("Pembaruan tersedia: ") + remoteName)
                                .setMessage(T("Versi terpasang: ") + currentVersionName()
                                        + T("\nVersi baru: ") + remoteName
                                        + (shownBytes > 0
                                                ? T("\nUkuran unduhan: ")
                                                        + formatSize(shownBytes)
                                                        + (finalUseDelta
                                                                ? T(" (patch delta, hanya bagian yang berubah)")
                                                                : T(""))
                                                : T(""))
                                        + (notes.isEmpty() ? T("") : T("\n\n") + notes)
                                        + T("\n\nFileBebas akan mengunduh dan ")
                                        + T("memverifikasinya. Anda tinggal mengetuk ")
                                        + T("Install. Data dan pairing ADB tetap utuh."))
                                .setPositiveButton(T("Unduh & perbarui"), (d, w) -> {
                                    if (finalUseDelta) {
                                        downloadDeltaUpdate(finalPatchParts, finalPatchSha256,
                                                sha256, remoteName,
                                                () -> downloadUpdate(apkUrl, apkParts,
                                                        sha256, remoteName, encoding),
                                                downloadBytes);
                                    } else {
                                        downloadUpdate(apkUrl, apkParts, sha256,
                                                remoteName, encoding);
                                    }
                                })
                                .setNegativeButton(T("Nanti"), null)
                                .show();
                    } else if (manual) {
                        toast(T("Sudah versi terbaru (") + currentVersionName() + T(")."));
                    }
                });
            } catch (Exception e) {
                if (manual) {
                    runOnUiThread(() -> toast(T("Gagal memeriksa pembaruan: ")
                            + e.getMessage()));
                }
            }
        }).start();
    }

    private void showUpdateUrlDialog() {
        EditText input = new EditText(this);
        input.setHint(T("Tautan file pembaruan (update.json)"));
        input.setSingleLine(true);
        int pad = dp(20);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(pad, dp(8), pad, 0);
        TextView info = new TextView(this);
        info.setText(T("Alamat pembaruan belum diatur. Tempel tautan file ")
                + T("pembaruan FileBebas di sini sekali saja; setelah itu ")
                + T("pembaruan cukup dari menu ini, tanpa install manual."));
        wrap.addView(info);
        wrap.addView(input);
        new AlertDialog.Builder(this)
                .setTitle(T("Periksa pembaruan"))
                .setView(wrap)
                .setPositiveButton(T("Simpan & periksa"), (d, w) -> {
                    String url = input.getText().toString().trim();
                    if (!url.startsWith(T("https://"))) {
                        toast(T("Tautan harus diawali https://"));
                        return;
                    }
                    getSharedPreferences(T("filebebas"), MODE_PRIVATE).edit()
                            .putString(T("update_url"), url)
                            .remove(T("update_last_check")).apply();
                    checkForUpdate(true);
                })
                .setNegativeButton(T("Batal"), null)
                .show();
    }

    private String httpGetText(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setInstanceFollowRedirects(true);
        try (InputStream in = conn.getInputStream();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString(T("UTF-8"));
        } finally {
            conn.disconnect();
        }
    }

    /** Unduh patch delta kecil, susun APK baru dari APK terpasang,
     *  verifikasi SHA-256 + paket + versi + tanda tangan. Bila patch
     *  gagal/rusak, tawarkan unduhan utuh sebagai cadangan; aplikasi
     *  terpasang dan data tidak pernah berubah sebelum verifikasi. */
    private void downloadDeltaUpdate(java.util.List<String> patchParts,
                                     String patchSha256, String expectedSha256,
                                     String remoteName, Runnable fullFallback,
                                     long fullDownloadBytes) {
        for (String u : patchParts) {
            if (!u.startsWith(T("https://"))) {
                toast(T("Tautan unduhan tidak aman (harus https)."));
                return;
            }
        }
        ProgressDialog progress = new ProgressDialog(this);
        progress.setTitle(T("Mengunduh FileBebas ") + remoteName);
        progress.setMessage(T("Mohon tunggu…"));
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setCancelable(false);
        progress.show();
        new Thread(() -> {
            File temp = new File(getCacheDir(), T("FileBebas-patch.download"));
            try {
                // Gabung semua bagian patch apa adanya dulu, baru decode
                // Base64 sekali (pelajaran bug bad base-64 1.4.11).
                try (OutputStream out = new FileOutputStream(temp)) {
                    for (int i = 0; i < patchParts.size(); i++) {
                        HttpURLConnection conn = (HttpURLConnection)
                                new URL(patchParts.get(i)).openConnection();
                        conn.setConnectTimeout(15000);
                        conn.setReadTimeout(30000);
                        conn.setInstanceFollowRedirects(true);
                        try (InputStream in = conn.getInputStream()) {
                            byte[] buf = new byte[64 * 1024];
                            int n;
                            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        } finally {
                            conn.disconnect();
                        }
                        final int pct = (int) ((i + 1) * 100 / patchParts.size());
                        runOnUiThread(() -> progress.setProgress(pct));
                    }
                }
                byte[] patch;
                try (InputStream in = new java.util.zip.GZIPInputStream(
                                new android.util.Base64InputStream(
                                        new FileInputStream(temp),
                                        android.util.Base64.DEFAULT));
                     ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        if (out.size() > DeltaPatch.MAX_APK_BYTES) {
                            throw new Exception(T("Patch terlalu besar."));
                        }
                    }
                    patch = out.toByteArray();
                }
                String actualPatchSha = bytesToHex(
                        MessageDigest.getInstance(T("SHA-256")).digest(patch));
                if (!actualPatchSha.equalsIgnoreCase(patchSha256.trim())) {
                    throw new Exception(T("Patch tidak cocok (SHA-256 berbeda)."));
                }
                String installedPath = getApplicationInfo().sourceDir;
                byte[] oldApk;
                try (InputStream in = new FileInputStream(installedPath);
                     ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    oldApk = out.toByteArray();
                }
                byte[] newApk = DeltaPatch.apply(oldApk, patch);
                String actualSha = bytesToHex(
                        MessageDigest.getInstance(T("SHA-256")).digest(newApk));
                if (expectedSha256 == null || expectedSha256.isEmpty()
                        || !actualSha.equalsIgnoreCase(expectedSha256.trim())) {
                    throw new Exception(T("Hasil patch tidak cocok (SHA-256 berbeda). ")
                            + T("Pembaruan dibatalkan demi keamanan."));
                }
                File dest = new File(getCacheDir(), T("FileBebas-update.apk"));
                try (OutputStream out = new FileOutputStream(dest)) {
                    out.write(newApk);
                }
                verifyUpdateApk(dest);
                runOnUiThread(() -> {
                    progress.dismiss();
                    toast(T("Unduhan terverifikasi. Ketuk Install untuk memperbarui."));
                    launchView(SimpleProvider.uriFor(dest),
                            T("application/vnd.android.package-archive"));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    progress.dismiss();
                    new AlertDialog.Builder(this)
                            .setTitle(T("Patch delta gagal"))
                            .setMessage(T("Patch delta tidak bisa dipakai (")
                                    + e.getMessage()
                                    + T("). Aplikasi dan data Anda tidak berubah. ")
                                    + T("Unduh versi utuh sebagai cadangan")
                                    + (fullDownloadBytes > 0
                                            ? T(" (") + formatSize(fullDownloadBytes) + T(")")
                                            : T(""))
                                    + T("?"))
                            .setPositiveButton(T("Unduh versi utuh"),
                                    (d, w) -> fullFallback.run())
                            .setNegativeButton(T("Batal"), null)
                            .show();
                });
            } finally {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        }).start();
    }

    private void downloadUpdate(String apkUrl, java.util.List<String> apkParts,
                                String expectedSha256, String remoteName,
                                String encoding) {
        java.util.List<String> urls = new ArrayList<>();
        if (apkParts != null && !apkParts.isEmpty()) urls.addAll(apkParts);
        else urls.add(apkUrl);
        for (String u : urls) {
            if (!u.startsWith(T("https://"))) {
                toast(T("Tautan unduhan tidak aman (harus https)."));
                return;
            }
        }
        ProgressDialog progress = new ProgressDialog(this);
        progress.setTitle(T("Mengunduh FileBebas ") + remoteName);
        progress.setMessage(T("Mohon tunggu…"));
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setCancelable(false);
        progress.show();
        new Thread(() -> {
            File temp = new File(getCacheDir(), T("FileBebas-update.download"));
            try {
                File dest = new File(getCacheDir(), T("FileBebas-update.apk"));
                MessageDigest digest = MessageDigest.getInstance(T("SHA-256"));
                // Format hemat data: APK dikompres gzip dulu, lalu dipecah
                // sebagai teks Base64 (.apk.gz.b64.NNN). Format lama
                // (.apk.b64.NNN) tetap didukung.
                boolean gzipped = encoding != null
                        && encoding.toLowerCase(Locale.ROOT).contains(T("gzip"));
                boolean encoded = false;
                for (String u : urls) {
                    if (u.contains(T(".gz"))) gzipped = true;
                    if (u.contains(T(".b64"))) encoded = true;
                }
                // Tahap 1: unduh semua bagian apa adanya, gabung jadi satu
                // file sementara. Base64 TIDAK dibuka per bagian: batas
                // bagian bisa jatuh di tengah kelompok 4 karakter Base64
                // dan decoder Android menolaknya ("bad base-64", bug
                // 1.4.11). Penggabungan dulu membuat batas itu hilang.
                try (OutputStream out = new FileOutputStream(temp)) {
                    for (int partIndex = 0; partIndex < urls.size(); partIndex++) {
                        String partUrl = urls.get(partIndex);
                        HttpURLConnection conn =
                                (HttpURLConnection) new URL(partUrl).openConnection();
                        conn.setConnectTimeout(15000);
                        conn.setReadTimeout(30000);
                        conn.setInstanceFollowRedirects(true);
                        try {
                            InputStream in = conn.getInputStream();
                            byte[] buf = new byte[64 * 1024];
                            int n;
                            while ((n = in.read(buf)) > 0) {
                                out.write(buf, 0, n);
                            }
                            in.close();
                        } finally {
                            conn.disconnect();
                        }
                        final int pct = (int) ((partIndex + 1) * 100 / urls.size());
                        runOnUiThread(() -> progress.setProgress(pct));
                    }
                }
                // Tahap 2: buka Base64 (sekali, atas gabungan utuh) lalu
                // gzip bila ada, sambil menghitung SHA-256 APK hasil akhir.
                InputStream decoded = new FileInputStream(temp);
                if (encoded) {
                    decoded = new android.util.Base64InputStream(decoded,
                            android.util.Base64.DEFAULT);
                }
                if (gzipped) {
                    decoded = new java.util.zip.GZIPInputStream(decoded);
                }
                try (InputStream in = decoded;
                     OutputStream out = new FileOutputStream(dest)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        digest.update(buf, 0, n);
                    }
                }
                String actualSha = bytesToHex(digest.digest());
                if (expectedSha256 != null && !expectedSha256.isEmpty()
                        && !actualSha.equalsIgnoreCase(expectedSha256.trim())) {
                    throw new Exception(T("Hasil unduhan tidak cocok (SHA-256 berbeda). ")
                            + T("Pembaruan dibatalkan demi keamanan."));
                }
                verifyUpdateApk(dest);
                runOnUiThread(() -> {
                    progress.dismiss();
                    toast(T("Unduhan terverifikasi. Ketuk Install untuk memperbarui."));
                    launchView(SimpleProvider.uriFor(dest),
                            T("application/vnd.android.package-archive"));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    progress.dismiss();
                    toast(T("Pembaruan gagal: ") + e.getMessage());
                });
            } finally {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        }).start();
    }

    private String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format(Locale.ROOT, T("%02x"), b));
        return sb.toString();
    }

    /** APK pembaruan harus paket yang sama, versi lebih baru, tanda tangan sama. */
    private void verifyUpdateApk(File apk) throws Exception {
        PackageManager pm = getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (archive == null) throw new Exception(T("File unduhan bukan APK yang valid."));
        if (!getPackageName().equals(archive.packageName)) {
            throw new Exception(T("Paket APK berbeda (") + archive.packageName + T(")."));
        }
        int archiveCode = Build.VERSION.SDK_INT >= 28
                ? (int) archive.getLongVersionCode() : archive.versionCode;
        if (archiveCode <= currentVersionCode()) {
            throw new Exception(T("Versi unduhan tidak lebih baru dari yang terpasang."));
        }
        PackageInfo installed = pm.getPackageInfo(getPackageName(), flags);
        String installedCert = firstCertHash(installed);
        String archiveCert = firstCertHash(archive);
        if (installedCert == null || !installedCert.equals(archiveCert)) {
            throw new Exception(T("Tanda tangan APK berbeda. Pembaruan dibatalkan."));
        }
    }

    private String firstCertHash(PackageInfo info) {
        try {
            byte[] cert;
            if (Build.VERSION.SDK_INT >= 28 && info.signingInfo != null) {
                cert = info.signingInfo.getApkContentsSigners()[0].toByteArray();
            } else if (info.signatures != null && info.signatures.length > 0) {
                cert = info.signatures[0].toByteArray();
            } else {
                return null;
            }
            return bytesToHex(MessageDigest.getInstance(T("SHA-256")).digest(cert));
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ Panduan

    // ------------------------------------------------------ Halaman utama

    private static class StorageInfo {
        String name;
        String path;
        long total;
        long free;
        boolean primary;
        boolean removable;
        long used() { return Math.max(0, total - free); }
    }

    /** Lingkaran donat: bagian berwarna = terpakai, abu = bebas. */
    private class DonutView extends View {
        private final long used;
        private final long total;
        private final boolean big;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        DonutView(long used, long total, boolean big) {
            super(MainActivity.this);
            this.used = used;
            this.total = total;
            this.big = big;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight());
            float stroke = dp(big ? 26 : 13);
            float pad = stroke / 2f + dp(2);
            RectF rect = new RectF(pad, pad, size - pad, size - pad);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.BUTT);
            // bebas (abu)
            paint.setColor(isDarkTheme() ? 0xFF3A3A40 : 0xFFE3E8EE);
            canvas.drawArc(rect, 0, 360, false, paint);
            // terpakai (teal), mulai dari atas
            float percent = total > 0 ? (float) used / total : 0f;
            paint.setColor(0xFF0E9E9E);
            canvas.drawArc(rect, -90, 360f * percent, false, paint);
            // teks tengah
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setColor(cText());
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextSize(dp(big ? 34 : 17));
            String pct = String.format(new Locale(T("id"), T("ID")), T("%.0f%%"), percent * 100);
            canvas.drawText(pct, size / 2f, size / 2f + dp(big ? 4 : 2), textPaint);
            textPaint.setTypeface(Typeface.DEFAULT);
            textPaint.setColor(cSub());
            textPaint.setTextSize(dp(big ? 13 : 9));
            canvas.drawText(T("terpakai"), size / 2f, size / 2f + dp(big ? 24 : 15), textPaint);
        }
    }

    private List<StorageInfo> mountedStorages() {
        List<StorageInfo> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        try {
            StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
            if (sm != null) {
                for (StorageVolume volume : sm.getStorageVolumes()) {
                    if (!Environment.MEDIA_MOUNTED.equals(volume.getState())
                            && !Environment.MEDIA_MOUNTED_READ_ONLY.equals(volume.getState())) {
                        continue;
                    }
                    File dir = Build.VERSION.SDK_INT >= 30 ? volume.getDirectory() : null;
                    if (dir == null) continue;
                    String path = dir.getAbsolutePath();
                    if (!seen.add(path)) continue;
                    StorageInfo info = new StorageInfo();
                    info.path = path;
                    info.primary = volume.isPrimary();
                    info.removable = volume.isRemovable();
                    String desc = null;
                    try {
                        desc = volume.getDescription(this);
                    } catch (Exception ignored) {
                    }
                    if (info.primary) {
                        info.name = T("Ponsel Saya");
                    } else if (desc != null && !desc.trim().isEmpty()) {
                        info.name = desc;
                    } else {
                        info.name = info.removable ? T("Kartu SD / USB") : T("Penyimpanan");
                    }
                    try {
                        StatFs stat = new StatFs(path);
                        info.total = stat.getTotalBytes();
                        info.free = stat.getAvailableBytes();
                    } catch (Exception ignored) {
                    }
                    result.add(info);
                }
            }
        } catch (Exception ignored) {
        }
        if (result.isEmpty()) {
            StorageInfo info = new StorageInfo();
            info.name = T("Ponsel Saya");
            info.path = SDCARD;
            info.primary = true;
            try {
                StatFs stat = new StatFs(SDCARD);
                info.total = stat.getTotalBytes();
                info.free = stat.getAvailableBytes();
            } catch (Exception ignored) {
            }
            result.add(info);
        }
        Collections.sort(result, (a, b) -> Boolean.compare(b.primary, a.primary));
        return result;
    }

    private String formatBytes(long bytes) {
        Locale id = new Locale(T("id"), T("ID"));
        if (bytes >= 1024L * 1024 * 1024) {
            return String.format(id, T("%.2f GB"), bytes / (1024.0 * 1024 * 1024));
        }
        if (bytes >= 1024L * 1024) {
            return String.format(id, T("%.0f MB"), bytes / (1024.0 * 1024));
        }
        if (bytes >= 1024) {
            return String.format(id, T("%.0f KB"), bytes / 1024.0);
        }
        return bytes + T(" B");
    }

    private void showBrowser() {
        homeVisible = false;
        settingsVisible = false;
        settingsSub = null;
        if (settingsScroll != null) settingsScroll.setVisibility(View.GONE);
        if (selectionMode) exitSelection();
        if (homeScroll != null) homeScroll.setVisibility(View.GONE);
        if (headerView != null) headerView.setVisibility(View.VISIBLE);
        if (statusView != null) statusView.setVisibility(View.VISIBLE);
        if (menuRowView != null) menuRowView.setVisibility(View.GONE);
        if (pathRowView != null) pathRowView.setVisibility(View.VISIBLE);
        if (listFrameView != null) listFrameView.setVisibility(View.VISIBLE);
        applyViewMode();
        if (bottomView != null) bottomView.setVisibility(View.VISIBLE);
        updateCopyDestBar();
    }

    private TextView homeText(String text, float size, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(size);
        if (color == 0xFF111111 || color == 0xFF1A1A1A
                || color == 0xFF222222 || color == 0xFF333333) color = cText();
        else if (color == 0xFF888888 || color == 0xFF666666
                || color == 0xFF777777 || color == 0xFF999999) color = cSub();
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private void showHome() {
        homeVisible = true;
        settingsVisible = false;
        settingsSub = null;
        if (settingsScroll != null) settingsScroll.setVisibility(View.GONE);
        if (selectionMode) exitSelection();
        virtualTitle = null;
        mode = MODE_NORMAL;
        if (progressBar != null) progressBar.setVisibility(View.GONE);
        if (headerView != null) headerView.setVisibility(View.GONE);
        if (statusView != null) statusView.setVisibility(View.GONE);
        if (menuRowView != null) menuRowView.setVisibility(View.GONE);
        if (pathRowView != null) pathRowView.setVisibility(View.GONE);
        if (searchBox != null) searchBox.setVisibility(View.GONE);
        if (listFrameView != null) listFrameView.setVisibility(View.GONE);
        if (listView != null) listView.setVisibility(View.GONE);
        if (gridView != null) gridView.setVisibility(View.GONE);
        if (bottomView != null) bottomView.setVisibility(View.GONE);
        homeScroll.setVisibility(View.VISIBLE);
        updateCopyDestBar();
        homeContent.removeAllViews();

        List<StorageInfo> storages = mountedStorages();
        StorageInfo primary = storages.get(0);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView homeTitle = homeText(T("File Manager"), 30, 0xFF111111, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleRow.addView(homeTitle, titleLp);
        ImageView gear = new ImageView(this);
        gear.setImageDrawable(new GearDrawable(cText()));
        gear.setPadding(dp(10), dp(10), dp(10), dp(10));
        gear.setContentDescription(T("Pengaturan"));
        gear.setOnClickListener(v -> showSettings());
        titleRow.addView(gear, new LinearLayout.LayoutParams(dp(48), dp(48)));
        homeContent.addView(titleRow);

        EditText homeSearch = new EditText(this);
        homeSearch.setHint(T("🔍  Cari file di semua penyimpanan…"));
        homeSearch.setSingleLine(true);
        homeSearch.setTextSize(15);
        homeSearch.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        homeSearch.setTextColor(cText());
        homeSearch.setHintTextColor(cSub());
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(cSearchBg());
        searchBg.setCornerRadius(dp(14));
        homeSearch.setBackground(searchBg);
        homeSearch.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.setMargins(0, dp(14), 0, dp(6));
        homeSearch.setLayoutParams(searchLp);
        homeSearch.setOnEditorActionListener((v, actionId, event) -> {
            String q = homeSearch.getText().toString().trim();
            if (!q.isEmpty()) searchAllFiles(q);
            return true;
        });
        homeContent.addView(homeSearch);

        // Lingkaran besar: terpakai + bebas dalam satu lingkaran
        DonutView bigDonut = new DonutView(primary.used(), primary.total, true);
        LinearLayout.LayoutParams donutLp = new LinearLayout.LayoutParams(dp(230), dp(230));
        donutLp.gravity = Gravity.CENTER_HORIZONTAL;
        donutLp.setMargins(0, dp(14), 0, dp(6));
        bigDonut.setLayoutParams(donutLp);
        homeContent.addView(bigDonut);

        TextView usage = homeText(formatBytes(primary.used()) + T(" Terpakai / ")
                + formatBytes(primary.total) + T("   •   Bebas ") + formatBytes(primary.free),
                15, 0xFF333333, true);
        usage.setGravity(Gravity.CENTER);
        homeContent.addView(usage);

        TextView legend = homeText(T("● Terpakai        ● Bebas"), 13, 0xFF0E9E9E, false);
        legend.setGravity(Gravity.CENTER);
        homeContent.addView(legend);

        TextView manage = homeText(T("Kelola penyimpanan ›"), 14, 0xFF2563EB, false);
        manage.setGravity(Gravity.CENTER);
        manage.setPadding(0, dp(6), 0, dp(4));
        manage.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
            } catch (Exception e) {
                toast(T("Pengaturan penyimpanan tidak tersedia di HP ini."));
            }
        });
        homeContent.addView(manage);

        // Kategori seperti halaman utama file manager bawaan
        String[][] categories = {
                {T("🖼️"), T("Gambar")}, {T("📁"), T("Dokumen")}, {T("🎵"), T("Audio")}, {T("🎬"), T("Video")},
                {T("📦"), T("Zips")}, {T("🤖"), T("APK")}, {T("📥"), T("Terima")}, {T("⬇️"), T("Unduhan")}};
        for (int row = 0; row < 2; row++) {
            LinearLayout catRow = new LinearLayout(this);
            catRow.setOrientation(LinearLayout.HORIZONTAL);
            catRow.setPadding(0, dp(10), 0, 0);
            for (int col = 0; col < 4; col++) {
                String[] cat = categories[row * 4 + col];
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                TextView icon = homeText(cat[0], 30, 0xFF111111, false);
                icon.setGravity(Gravity.CENTER);
                cell.addView(icon);
                TextView label = homeText(cat[1], 14, 0xFF222222, false);
                label.setGravity(Gravity.CENTER);
                cell.addView(label);
                cell.setPadding(0, dp(8), 0, dp(8));
                cell.setOnClickListener(v -> openCategory(cat[1]));
                catRow.addView(cell, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            homeContent.addView(catRow);
        }

        // Lokasi: semua penyimpanan terpasang, masing-masing dengan lingkarannya
        TextView lokasi = homeText(T("Lokasi"), 15, 0xFF888888, false);
        lokasi.setPadding(0, dp(22), 0, dp(4));
        homeContent.addView(lokasi);

        for (StorageInfo info : storages) {
            homeContent.addView(storageRow(info));
        }
        boolean hasRemovable = false;
        for (StorageInfo info : storages) if (info.removable) hasRemovable = true;
        if (!hasRemovable) {
            homeContent.addView(simpleHomeRow(T("💾"), T("Kartu SD"),
                    T("Tidak terpasang"), v -> toast(T("Kartu SD / USB tidak terpasang."))));
        }
        homeContent.addView(simpleHomeRow(T("🔓"), T("Android/data (ADB)"),
                T("Folder terbatas, tanpa root"), v -> gotoRestricted(SDCARD + T("/Android/data"))));
        homeContent.addView(simpleHomeRow(T("🔓"), T("Android/obb (ADB)"),
                T("Folder terbatas, tanpa root"), v -> gotoRestricted(SDCARD + T("/Android/obb"))));
        homeContent.addView(simpleHomeRow(T("🔄"), T("Periksa pembaruan"),
                T("Versi terpasang: ") + currentVersionName()
                        + T(" — unduh & pasang versi baru dari dalam aplikasi"),
                v -> checkForUpdate(true)));
        homeContent.addView(simpleHomeRow(T("❤️"), T("Favorit"),
                favoritePaths().size() + T(" item"), v -> openFavorites()));
        homeContent.addView(simpleHomeRow(T("🕐"), T("Terbaru"),
                T("File yang baru diubah"), v -> openRecent()));

        // Tab bawah: Terbaru | File Manager
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(0, dp(24), 0, 0);
        TextView tabRecent = homeText(T("🕐\nTerbaru"), 14, 0xFF888888, false);
        tabRecent.setGravity(Gravity.CENTER);
        tabRecent.setOnClickListener(v -> openRecent());
        tabs.addView(tabRecent, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView tabBrowser = homeText(T("▦\nFile Manager"), 14, 0xFF2563EB, true);
        tabBrowser.setGravity(Gravity.CENTER);
        tabs.addView(tabBrowser, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        homeContent.addView(tabs);

        if (statusView != null) {
            statusView.setText(T("Halaman utama • ") + storages.size()
                    + T(" penyimpanan terpasang • bebas ") + formatBytes(primary.free));
        }
    }

    private View storageRow(StorageInfo info) {
        LinearLayout rowLayout = new LinearLayout(this);
        rowLayout.setOrientation(LinearLayout.HORIZONTAL);
        rowLayout.setGravity(Gravity.CENTER_VERTICAL);
        rowLayout.setPadding(0, dp(10), 0, dp(10));

        DonutView donut = new DonutView(info.used(), info.total, false);
        rowLayout.addView(donut, new LinearLayout.LayoutParams(dp(76), dp(76)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), 0, dp(6), 0);
        texts.addView(homeText((info.primary ? T("📱 ") : T("💾 ")) + info.name,
                17, 0xFF111111, false));
        texts.addView(homeText(formatBytes(info.used()) + T(" terpakai dari ")
                + formatBytes(info.total), 13, 0xFF666666, false));
        texts.addView(homeText(T("Bebas ") + formatBytes(info.free), 13, 0xFF0E9E9E, false));
        rowLayout.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        rowLayout.addView(homeText(T("›"), 22, 0xFF999999, false));
        rowLayout.setOnClickListener(v -> {
            if (!isAllFilesGranted()) {
                requestAllFiles();
                return;
            }
            mode = MODE_NORMAL;
            currentPath = info.path;
            loadCurrent();
        });
        return rowLayout;
    }

    private View simpleHomeRow(String icon, String title, String subtitle,
                               View.OnClickListener listener) {
        LinearLayout rowLayout = new LinearLayout(this);
        rowLayout.setOrientation(LinearLayout.HORIZONTAL);
        rowLayout.setGravity(Gravity.CENTER_VERTICAL);
        rowLayout.setPadding(dp(10), dp(14), 0, dp(14));
        TextView iconView = homeText(icon, 22, 0xFF111111, false);
        iconView.setGravity(Gravity.CENTER);
        rowLayout.addView(iconView, new LinearLayout.LayoutParams(dp(56),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), 0, dp(6), 0);
        texts.addView(homeText(title, 17, 0xFF111111, false));
        texts.addView(homeText(subtitle, 13, 0xFF888888, false));
        rowLayout.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        rowLayout.addView(homeText(T("›"), 22, 0xFF999999, false));
        rowLayout.setOnClickListener(listener);
        return rowLayout;
    }

    // ------------------------------------------- Kategori / terbaru / cari

    private void openCategory(String category) {
        Uri uri;
        String selection = null;
        String[] args = null;
        switch (Lang.key(category)) {
            case "Gambar":
                uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                break;
            case "Video":
                uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
                break;
            case "Audio":
                uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
                break;
            case "Dokumen":
                uri = MediaStore.Files.getContentUri(T("external"));
                selection = MediaStore.Files.FileColumns.MIME_TYPE + T(" LIKE 'application/%'")
                        + T(" OR ") + MediaStore.Files.FileColumns.MIME_TYPE + T(" LIKE 'text/%'");
                break;
            case "Zips":
                uri = MediaStore.Files.getContentUri(T("external"));
                selection = MediaStore.Files.FileColumns.DATA + T(" LIKE '%.zip'")
                        + T(" OR ") + MediaStore.Files.FileColumns.DATA + T(" LIKE '%.rar'")
                        + T(" OR ") + MediaStore.Files.FileColumns.DATA + T(" LIKE '%.7z'");
                break;
            case "APK":
                uri = MediaStore.Files.getContentUri(T("external"));
                selection = MediaStore.Files.FileColumns.DATA + T(" LIKE '%.apk'");
                break;
            case "Terima":
                uri = MediaStore.Files.getContentUri(T("external"));
                selection = MediaStore.Files.FileColumns.DATA + T(" LIKE '%/Download/%'")
                        + T(" OR ") + MediaStore.Files.FileColumns.DATA + T(" LIKE '%/Bluetooth/%'");
                break;
            default: // Unduhan
                uri = Build.VERSION.SDK_INT >= 29
                        ? MediaStore.Downloads.EXTERNAL_CONTENT_URI
                        : MediaStore.Files.getContentUri(T("external"));
                if (Build.VERSION.SDK_INT < 29) {
                    selection = MediaStore.Files.FileColumns.DATA + T(" LIKE '%/Download/%'");
                }
                break;
        }
        loadVirtualList(category, uri, selection, args);
    }

    private void openRecent() {
        loadVirtualList(T("Terbaru"), MediaStore.Files.getContentUri(T("external")), null, null);
    }

    /** Menu Terbaru hanya menampilkan file yang jelas: punya ekstensi
     *  yang dikenal dan tidak berada di folder cache/tersembunyi
     *  aplikasi (mis. file acak WhatsApp dan sejenisnya). Foto/video
     *  WhatsApp yang namanya jelas tetap tampil. */
    static boolean isClearRecentFile(String path, String name, long size) {
        if (path == null || name == null || size <= 0) return false;
        if (name.startsWith(".")) return false;
        String p = path.toLowerCase(Locale.ROOT);
        String[] hiddenParts = {"/android/data/", "/android/obb/",
                "/.thumbnails/", "/cache/", "/.cache/", "/.shared/",
                ".statuses", "/whatsapp/.", "/.trash", "/.trashed"};
        for (String part : hiddenParts) if (p.contains(part)) return false;
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return false;
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        String[] clearExts = {"jpg", "jpeg", "png", "gif", "webp", "bmp", "heic",
                "mp4", "mkv", "mov", "avi", "webm", "3gp",
                "mp3", "wav", "ogg", "m4a", "flac", "aac", "opus",
                "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
                "txt", "md", "csv", "epub", "mobi",
                "zip", "rar", "7z", "tar", "gz", "apk", "dat"};
        for (String clear : clearExts) if (ext.equals(clear)) return true;
        return false;
    }

    private void searchAllFiles(String query) {
        loadVirtualList(T("Hasil cari: ") + query,
                MediaStore.Files.getContentUri(T("external")),
                MediaStore.Files.FileColumns.DISPLAY_NAME + T(" LIKE ?"),
                new String[]{T("%") + query + T("%")});
    }

    private void loadVirtualList(String title, Uri uri, String selection, String[] args) {
        if (!isAllFilesGranted()) {
            requestAllFiles();
            toast(T("Aktifkan Akses semua file dulu agar kategori bisa dibaca."));
            return;
        }
        mode = MODE_NORMAL;
        currentPath = SDCARD;
        virtualTitle = title;
        showBrowser();
        if (bottomView != null) bottomView.setVisibility(View.GONE);
        searchBox.setText(T(""));
        updateStatus();
        final int generation = ++loadGeneration;
        if (progressBar != null) progressBar.setVisibility(View.VISIBLE);
        new Thread(() -> {
            List<Entry> result = new ArrayList<>();
            String error = null;
            String[] projection = Build.VERSION.SDK_INT >= 29
                    ? new String[]{
                            MediaStore.Files.FileColumns.DATA,
                            MediaStore.Files.FileColumns.DISPLAY_NAME,
                            MediaStore.Files.FileColumns.SIZE,
                            MediaStore.Files.FileColumns.DATE_MODIFIED,
                            MediaStore.Files.FileColumns.RELATIVE_PATH}
                    : new String[]{
                            MediaStore.Files.FileColumns.DATA,
                            MediaStore.Files.FileColumns.DISPLAY_NAME,
                            MediaStore.Files.FileColumns.SIZE,
                            MediaStore.Files.FileColumns.DATE_MODIFIED};
            try (Cursor cursor = getContentResolver().query(uri, projection,
                    selection, args,
                    MediaStore.Files.FileColumns.DATE_MODIFIED + T(" DESC"))) {
                boolean recentOnly = title.equals(T("Terbaru"));
                int scanned = 0;
                if (cursor != null) {
                    while (cursor.moveToNext() && result.size() < 500
                            && scanned < 5000) {
                        scanned++;
                        String path = cursor.getString(0);
                        String displayName = cursor.getString(1);
                        if ((path == null || path.isEmpty())
                                && Build.VERSION.SDK_INT >= 29
                                && cursor.getColumnCount() > 4) {
                            String relative = cursor.getString(4);
                            if (relative != null && displayName != null) {
                                path = SDCARD + T("/") + relative
                                        + (relative.endsWith(T("/")) ? T("") : T("/"))
                                        + displayName;
                            }
                        }
                        if (path == null || path.isEmpty()) continue;
                        if (new File(path).isDirectory()) continue;
                        if (recentOnly && !isClearRecentFile(path,
                                displayName != null ? displayName
                                        : new File(path).getName(),
                                cursor.getLong(2))) {
                            continue;
                        }
                        Entry e = new Entry();
                        e.path = path;
                        e.name = cursor.getString(1);
                        if (e.name == null) e.name = new File(path).getName();
                        e.isDir = false;
                        e.size = cursor.getLong(2);
                        e.modified = cursor.getLong(3) * 1000L;
                        result.add(e);
                    }
                }
            } catch (Exception ex) {
                error = T("Gagal membaca ") + title + T(": ") + ex.getMessage();
            }
            final String finalError = error;
            runOnUiThread(() -> {
                if (generation != loadGeneration) return;
                if (progressBar != null) progressBar.setVisibility(View.GONE);
                allEntries.clear();
                allEntries.addAll(result);
                applyFilter();
                updateStatus();
                if (finalError != null) toast(finalError);
                else if (result.isEmpty()) toast(title + T(" kosong."));
            });
        }).start();
    }

    // ------------------------------------------------------------ Favorit

    private Set<String> favoritePaths() {
        return new HashSet<>(getSharedPreferences(T("filebebas"), MODE_PRIVATE)
                .getStringSet(T("favorites"), new HashSet<>()));
    }

    private boolean isFavorite(String path) {
        return path != null && favoritePaths().contains(path);
    }

    private void setFavorite(String path, boolean favorite) {
        if (path == null) return;
        Set<String> favorites = favoritePaths();
        if (favorite) favorites.add(path);
        else favorites.remove(path);
        getSharedPreferences(T("filebebas"), MODE_PRIVATE)
                .edit().putStringSet(T("favorites"), favorites).apply();
        toast(favorite ? T("Ditambahkan ke Favorit.") : T("Dihapus dari Favorit."));
    }

    private void openFavorites() {
        mode = MODE_NORMAL;
        currentPath = SDCARD;
        virtualTitle = T("Favorit");
        showBrowser();
        if (bottomView != null) bottomView.setVisibility(View.GONE);
        searchBox.setText(T(""));
        allEntries.clear();
        List<String> paths = new ArrayList<>(favoritePaths());
        Collections.sort(paths, String.CASE_INSENSITIVE_ORDER);
        for (String path : paths) {
            File f = new File(path);
            if (!f.exists()) continue;
            Entry e = new Entry();
            e.name = f.getName();
            e.path = path;
            e.isDir = f.isDirectory();
            e.size = e.isDir ? 0 : f.length();
            e.modified = f.lastModified();
            if (e.isDir) {
                String[] children = f.list();
                e.itemCount = children == null ? -1 : children.length;
            }
            allEntries.add(e);
        }
        applyFilter();
        updateStatus();
        if (allEntries.isEmpty()) {
            toast(T("Belum ada favorit. Tekan lama file/folder lalu pilih Tambah ke Favorit."));
        }
    }

    private void showIntro() {
        new AlertDialog.Builder(this)
                .setTitle(T("Selamat datang di FileBebas"))
                .setMessage(T("File manager Android 14 tanpa root:\n\n")
                        + T("1. Penyimpanan — semua folder umum (Download, DCIM, ")
                        + T("Documents, dll) bisa dibaca & ditulis.\n\n")
                        + T("2. ADB Langsung — untuk folder yang dibatasi Android ")
                        + T("(Android/data & Android/obb), TANPA install Shizuku dan ")
                        + T("tanpa komputer. Cukup nyalakan Wireless Debugging dan ")
                        + T("masukkan kode pairing 6 digit sekali. Tekan baris ")
                        + T("Android/data (ADB) di halaman utama dan ikuti panduannya.\n\n")
                        + T("Yang tetap tidak bisa tanpa root: /data/data milik aplikasi ")
                        + T("lain. Itu dikunci Android dan tidak ada aplikasi yang bisa ")
                        + T("membukanya tanpa root."))
                .setPositiveButton(T("Mulai"), null)
                .setNeutralButton(T("Panduan lengkap"), (d, w) -> showGuide())
                .show();
    }

    private void showGuide() {
        String text =
                T("CARA MEMBUKA FOLDER TERBATAS (Android/data & Android/obb) ")
                + T("DI ANDROID 14 TANPA ROOT DAN TANPA SHIZUKU\n\n")
                + T("Kenapa dibatasi? Sejak Android 11, aplikasi biasa tidak boleh masuk ")
                + T("folder milik aplikasi lain di Android/data dan Android/obb — bahkan ")
                + T("dengan izin \"Akses semua file\". Jalan resmi tanpa root adalah ")
                + T("ADB Wireless Debugging, yang berjalan dengan izin shell setelah Anda sendiri menyalakannya. ")
                + T("FileBebas membawa klien ADB sendiri, jadi Shizuku TIDAK perlu diinstall.\n\n")
                + T("CARA — ADB LANGSUNG DI FILEBEBAS (tanpa install apa-apa):\n")
                + T("1. Pastikan Wi-Fi menyala (tidak harus ada internet).\n")
                + T("2. Aktifkan Opsi Pengembang: Pengaturan > Tentang ponsel > ketuk ")
                + T("\"Nomor bentukan / Build number\" 7 kali.\n")
                + T("3. Di FileBebas tekan baris \"Android/data (ADB)\" > \"Pairing lewat notifikasi\". ")
                + T("Pengaturan akan terbuka dan notifikasi FileBebas muncul.\n")
                + T("4. Nyalakan \"Debugging nirkabel / Wireless debugging\", lalu ketuk ")
                + T("\"Pasangkan perangkat dengan kode pemasangan\". Muncul kode 6 digit.\n")
                + T("5. JANGAN tutup dialog kode itu. Tarik panel notifikasi ke bawah, ")
                + T("ketuk \"Masukkan kode\" pada notifikasi FileBebas, ketik kode 6 digitnya, kirim.\n")
                + T("6. Tunggu notifikasi \"Pairing berhasil\", ketuk untuk kembali ke FileBebas. ")
                + T("Folder Android/data sekarang bisa dibuka dan ditulis.\n")
                + T("Pairing hanya sekali. Setelah HP direstart, cukup nyalakan lagi Wireless ")
                + T("Debugging lalu tekan Android/data (ADB) > Hubungkan (tanpa kode lagi).\n\n")
                + T("Catatan penting:\n")
                + T("• Setelah HP direstart, Wireless Debugging mati dan harus dinyalakan lagi; ")
                + T("pairing tidak perlu diulang. Ini aturan Android untuk mode tanpa root.\n")
                + T("• Kode pairing adalah persetujuan Anda sebagai pemilik HP. Tidak ada ")
                + T("aplikasi yang bisa melewatinya — kalau ada yang menjanjikan bypass total ")
                + T("tanpa pairing/root, itu memakai celah keamanan atau berbohong.\n")
                + T("• /data/data (data privat internal aplikasi lain) tetap tidak bisa ")
                + T("dibuka tanpa root. Siapa pun yang menjanjikan itu tanpa root ")
                + T("sedang berbohong atau memakai celah keamanan.\n")
                + T("• Hati-hati menghapus isi Android/data aplikasi lain: data game/")
                + T("aplikasi bisa hilang. FileBebas memblokir penghapusan folder akarnya, ")
                + T("tetapi isi di dalamnya tanggung jawab Anda.\n\n")
                + T("Fitur: buat folder/file, edit file teks, ganti nama, hapus, ")
                + T("salin/potong/tempel (termasuk dari folder terbatas ke folder umum ")
                + T("dan sebaliknya), salin langsung ke tujuan, cari nama di folder, buka file ")
                + T("dengan aplikasi lain. Tekan lama file/folder untuk memilih; ikon tiga titik ") + T("di bawah membuka menu lengkap satu file.");
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(14);
        int pad = dp(20);
        tv.setPadding(pad, dp(12), pad, dp(12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle(T("Panduan FileBebas"))
                .setView(scroll)
                .setPositiveButton(T("Mengerti"), null)
                .show();
    }

    // ------------------------------------------------- Tema & preferensi

    private SharedPreferences prefs() {
        return getSharedPreferences(T("filebebas"), MODE_PRIVATE);
    }

    private boolean isDarkTheme() {
        String modePref = prefs().getString(T("theme_mode"), T("terang"));
        if (T("gelap").equals(modePref)) return true;
        if (T("sistem").equals(modePref)) {
            int night = getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            return night == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        }
        return false;
    }

    private int cBg() { return isDarkTheme() ? 0xFF121214 : Color.WHITE; }
    private int cSettingsBg() { return isDarkTheme() ? 0xFF121214 : 0xFFF2F2F4; }
    private int cCard() { return isDarkTheme() ? 0xFF1E1E22 : Color.WHITE; }
    private int cText() { return isDarkTheme() ? 0xFFF2F2F2 : 0xFF111111; }
    private int cSub() { return isDarkTheme() ? 0xFFAAAAAA : 0xFF888888; }
    private int cDivider() { return isDarkTheme() ? 0xFF333338 : 0xFFE9E9E9; }
    private int cSearchBg() { return isDarkTheme() ? 0xFF26262B : 0xFFF1F1F1; }
    private int cSelBg() { return isDarkTheme() ? 0xFF173D2C : 0xFFDFF3EA; }

    private void sortEntries(List<Entry> list) {
        final String by = prefs().getString(T("sort_by"), T("nama"));
        final boolean desc = prefs().getBoolean(T("sort_desc"), false);
        final boolean foldersFirst = prefs().getBoolean(T("folders_first"), true);
        Collections.sort(list, (a, b) -> {
            if (foldersFirst && a.isDir != b.isDir) return a.isDir ? -1 : 1;
            int r;
            if (T("tanggal").equals(by)) r = Long.compare(a.modified, b.modified);
            else if (T("ukuran").equals(by)) r = Long.compare(a.size, b.size);
            else r = a.name.compareToIgnoreCase(b.name);
            if (r == 0) r = a.name.compareToIgnoreCase(b.name);
            return desc ? -r : r;
        });
    }

    // ------------------------------------------------------ Pengaturan

    private void hideMainViewsForSettings() {
        homeVisible = false;
        settingsVisible = true;
        if (selectionMode) exitSelection();
        if (progressBar != null) progressBar.setVisibility(View.GONE);
        if (headerView != null) headerView.setVisibility(View.GONE);
        if (statusView != null) statusView.setVisibility(View.GONE);
        if (menuRowView != null) menuRowView.setVisibility(View.GONE);
        if (pathRowView != null) pathRowView.setVisibility(View.GONE);
        if (searchBox != null) searchBox.setVisibility(View.GONE);
        if (listFrameView != null) listFrameView.setVisibility(View.GONE);
        if (listView != null) listView.setVisibility(View.GONE);
        if (gridView != null) gridView.setVisibility(View.GONE);
        if (bottomView != null) bottomView.setVisibility(View.GONE);
        if (homeScroll != null) homeScroll.setVisibility(View.GONE);
        updateCopyDestBar();
        settingsScroll.setVisibility(View.VISIBLE);
        settingsScroll.scrollTo(0, 0);
    }

    private TextView settingsHeader(String title, boolean backToHome) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = new TextView(this);
        back.setText(T("←"));
        back.setTextSize(26);
        back.setTextColor(cText());
        back.setGravity(Gravity.CENTER);
        back.setContentDescription(T("Kembali"));
        back.setOnClickListener(v -> {
            if (backToHome) showHome();
            else showSettings();
        });
        row.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView t = homeText(title, 26, 0xFF111111, false);
        row.addView(t);
        settingsContent.addView(row);
        return t;
    }

    private LinearLayout settingsCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cCard());
        bg.setCornerRadius(dp(18));
        card.setBackground(bg);
        card.setPadding(dp(16), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(8), 0, dp(8));
        card.setLayoutParams(lp);
        settingsContent.addView(card);
        return card;
    }

    private void settingsSection(String title) {
        TextView t = homeText(title, 17, 0xFF111111, true);
        t.setPadding(dp(4), dp(18), 0, dp(2));
        settingsContent.addView(t);
    }

    private View settingsRow(String icon, String title, String subtitle,
                             View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(14), 0, dp(14));
        TextView iconView = new TextView(this);
        iconView.setText(icon);
        iconView.setTextSize(24);
        iconView.setTextColor(0xFF2F7CF6);
        iconView.setGravity(Gravity.CENTER);
        row.addView(iconView, new LinearLayout.LayoutParams(dp(52),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = homeText(title, 17, 0xFF111111, true);
        texts.addView(titleView);
        if (subtitle != null) texts.addView(homeText(subtitle, 13.5f, 0xFF888888, false));
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView chevron = homeText(T("›"), 24, 0xFF999999, false);
        chevron.setGravity(Gravity.CENTER);
        row.addView(chevron, new LinearLayout.LayoutParams(dp(36),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        if (listener != null) row.setOnClickListener(listener);
        return row;
    }

    private void addDivider(LinearLayout card) {
        View d = new View(this);
        d.setBackgroundColor(cDivider());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(dp(52), 0, dp(6), 0);
        card.addView(d, lp);
    }

    private String themeLabel() {
        String m = prefs().getString(T("theme_mode"), T("terang"));
        return T("gelap").equals(m) ? T("Gelap") : T("sistem").equals(m) ? T("Sistem") : T("Terang");
    }

    private void showSettings() {
        settingsSub = null;
        safeUnlocked = false;
        hideMainViewsForSettings();
        settingsContent.removeAllViews();
        settingsHeader(T("Pengaturan"), true);

        settingsSection(T("Lanjutan"));
        LinearLayout card1 = settingsCard();
        card1.addView(settingsRow(T("◎"), T("Analisis Penyimpanan"),
                T("Lihat ukuran per kategori file"), v -> showAnalysis()));
        addDivider(card1);
        card1.addView(settingsRow(T("🔒"), T("Folder aman"),
                T("File terlindungi PIN"), v -> openSafeFolder()));
        addDivider(card1);
        card1.addView(settingsRow(T("☰"), T("Daftar Berkas"),
                T("Tampilkan tersembunyi & urutan file"), v -> showListPrefs()));
        addDivider(card1);
        card1.addView(settingsRow(T("♻"), T("Sampah"),
                T("Lihat dan pulihkan file yang dihapus"), v -> showTrash()));
        addDivider(card1);
        card1.addView(settingsRow(T("☾"), T("Tema"), themeLabel(), v -> showThemePrefs()));

        settingsSection(T("Yang lain"));
        LinearLayout card2 = settingsCard();
        card2.addView(settingsRow(T("🌐"), T("Bahasa"),
                Lang.english ? "English" : T("Bahasa Indonesia"),
                v -> showLanguage()));
        addDivider(card2);
        card2.addView(settingsRow(T("↗"), T("Membagikan"),
                T("Bagikan dengan teman & keluarga"), v -> shareAppLink()));
        addDivider(card2);
        card2.addView(settingsRow(T("🛡"), T("Pribadi"), T("Kebijakan Privasi Kami"),
                v -> showPrivacy()));
    }

    private void beginSubPage(String title) {
        settingsSub = title;
        hideMainViewsForSettings();
        settingsContent.removeAllViews();
        settingsHeader(title, false);
    }

    private TextView settingsInfoText(String text) {
        TextView t = homeText(text, 14.5f, 0xFF666666, false);
        t.setPadding(dp(4), dp(10), dp(4), dp(4));
        t.setLineSpacing(0, 1.25f);
        settingsContent.addView(t);
        return t;
    }

    // --- Analisis Penyimpanan ---

    private void showAnalysis() {
        beginSubPage(T("Analisis Penyimpanan"));
        final LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        settingsContent.addView(holder);
        ProgressBar loading = new ProgressBar(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.setMargins(0, dp(30), 0, dp(10));
        loading.setLayoutParams(lp);
        holder.addView(loading);
        TextView wait = homeText(T("Menghitung ukuran file…"), 15, 0xFF888888, false);
        wait.setGravity(Gravity.CENTER);
        holder.addView(wait);
        final int generation = ++loadGeneration;
        new Thread(() -> {
            String[] cats = {T("Gambar"), T("Video"), T("Audio"), T("Dokumen"), T("Zips"), T("APK"), T("Lainnya")};
            long[] sizes = new long[cats.length];
            long[] counts = new long[cats.length];
            try (Cursor c = getContentResolver().query(
                    MediaStore.Files.getContentUri(T("external")),
                    new String[]{MediaStore.Files.FileColumns.DATA,
                            MediaStore.Files.FileColumns.SIZE,
                            MediaStore.Files.FileColumns.MIME_TYPE},
                    null, null, null)) {
                if (c != null) {
                    while (c.moveToNext()) {
                        String path = c.getString(0);
                        long size = c.isNull(1) ? 0 : c.getLong(1);
                        String mime = c.getString(2);
                        if (path == null || size <= 0) continue;
                        if (new File(path).isDirectory()) continue;
                        int idx = categoryIndex(path, mime);
                        sizes[idx] += size;
                        counts[idx]++;
                    }
                }
            } catch (Exception ignored) {
            }
            StorageInfo primary = mountedStorages().get(0);
            runOnUiThread(() -> {
                if (!settingsVisible || !T("Analisis Penyimpanan").equals(settingsSub)) return;
                if (generation != loadGeneration) return;
                holder.removeAllViews();
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(cCard());
                bg.setCornerRadius(dp(18));
                card.setBackground(bg);
                card.setPadding(dp(16), dp(12), dp(16), dp(12));
                holder.addView(card);
                card.addView(homeText(T("Total ") + formatBytes(primary.total)
                        + T(" • Terpakai ") + formatBytes(primary.used())
                        + T(" • Bebas ") + formatBytes(primary.free), 15, 0xFF111111, true));
                long max = 1;
                for (long s : sizes) max = Math.max(max, s);
                String[] icons = {T("🖼️"), T("🎬"), T("🎵"), T("📄"), T("📦"), T("🤖"), T("🗂️")};
                for (int i = 0; i < cats.length; i++) {
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(0, dp(12), 0, 0);
                    row.addView(homeText(icons[i] + T("  ") + cats[i] + T(" — ")
                            + formatBytes(sizes[i]) + T(" (") + counts[i] + T(" file)"),
                            15.5f, 0xFF111111, false));
                    LinearLayout barBg = new LinearLayout(this);
                    GradientDrawable bb = new GradientDrawable();
                    bb.setColor(cSearchBg());
                    bb.setCornerRadius(dp(6));
                    barBg.setBackground(bb);
                    View bar = new View(this);
                    GradientDrawable bf = new GradientDrawable();
                    bf.setColor(0xFF0E9E9E);
                    bf.setCornerRadius(dp(6));
                    bar.setBackground(bf);
                    int widthPct = (int) Math.max(2, sizes[i] * 100 / max);
                    barBg.addView(bar, new LinearLayout.LayoutParams(
                            0, dp(10), widthPct));
                    barBg.addView(new View(this), new LinearLayout.LayoutParams(
                            0, dp(10), 100 - widthPct));
                    LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
                    barLp.setMargins(0, dp(6), 0, 0);
                    row.addView(barBg, barLp);
                    card.addView(row);
                }
                TextView note = homeText(T("Angka kategori dihitung dari indeks media ")
                        + T("Android, jadi file sistem/aplikasi tidak ikut terhitung. ")
                        + T("Total/terpakai/bebas adalah angka penyimpanan sebenarnya."),
                        13, 0xFF888888, false);
                note.setPadding(0, dp(14), 0, 0);
                card.addView(note);
            });
        }).start();
    }

    private int categoryIndex(String path, String mime) {
        String name = path.toLowerCase(Locale.ROOT);
        if (name.endsWith(T(".apk"))) return 5;
        if (name.endsWith(T(".zip")) || name.endsWith(T(".rar")) || name.endsWith(T(".7z"))) return 4;
        if (mime != null) {
            if (mime.startsWith(T("image/"))) return 0;
            if (mime.startsWith(T("video/"))) return 1;
            if (mime.startsWith(T("audio/"))) return 2;
            if (mime.startsWith(T("text/")) || mime.equals(T("application/pdf"))
                    || mime.contains(T("document")) || mime.contains(T("spreadsheet"))
                    || mime.contains(T("presentation"))) return 3;
        }
        if (isImageName(name)) return 0;
        if (isVideoName(name)) return 1;
        if (name.endsWith(T(".mp3")) || name.endsWith(T(".wav")) || name.endsWith(T(".ogg"))
                || name.endsWith(T(".m4a")) || name.endsWith(T(".flac"))) return 2;
        if (name.endsWith(T(".pdf")) || name.endsWith(T(".doc")) || name.endsWith(T(".docx"))
                || name.endsWith(T(".xls")) || name.endsWith(T(".xlsx"))
                || name.endsWith(T(".ppt")) || name.endsWith(T(".pptx"))
                || isTextFile(name)) return 3;
        return 6;
    }

    // --- Pindah file aman (salin + verifikasi + hapus sumber) ---

    private long totalSize(File f) {
        if (!f.exists()) return -1;
        if (!f.isDirectory()) return f.length();
        long sum = 0;
        File[] kids = f.listFiles();
        if (kids == null) return -1;
        for (File k : kids) {
            long s = totalSize(k);
            if (s < 0) return -1;
            sum += s;
        }
        return sum;
    }

    private File uniqueDest(File dir, String name) {
        File dest = new File(dir, name);
        if (!dest.exists()) return dest;
        String base = name;
        String ext = T("");
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int i = 1; i < 1000; i++) {
            dest = new File(dir, base + T(" (") + i + T(")") + ext);
            if (!dest.exists()) return dest;
        }
        return dest;
    }

    /** Pindah src ke destDir/name (nama unik). Sumber hanya dihapus setelah
     *  salinan terverifikasi ukurannya; bila gagal, salinan parsial dibuang
     *  dan sumber tetap utuh. Mengembalikan file tujuan atau null. */
    private File moveVerified(File src, File destDir) {
        try {
            if (!src.exists()) return null;
            if (!destDir.exists() && !destDir.mkdirs()) return null;
            String srcCanon = src.getCanonicalPath();
            String destCanon = destDir.getCanonicalPath();
            if (destCanon.equals(srcCanon) || destCanon.startsWith(srcCanon + T("/"))) {
                return null;
            }
            File dest = uniqueDest(destDir, src.getName());
            long srcSize = totalSize(src);
            if (srcSize < 0) return null;
            if (!copyRecFile(src, dest)) {
                deleteRecFile(dest);
                return null;
            }
            if (totalSize(dest) != srcSize) {
                deleteRecFile(dest);
                return null;
            }
            if (!deleteRecFile(src)) {
                deleteRecFile(dest);
                return null;
            }
            return dest;
        } catch (Exception e) {
            return null;
        }
    }

    // --- Folder aman ---

    private File safeDir() {
        File dir = new File(getFilesDir(), T("folder_aman"));
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private String hashPin(String salt, String pin) {
        try {
            MessageDigest md = MessageDigest.getInstance(T("SHA-256"));
            byte[] digest = md.digest((salt + T(":") + pin).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format(T("%02x"), b));
            return sb.toString();
        } catch (Exception e) {
            return T("");
        }
    }

    private boolean hasSafePin() {
        return prefs().getString(T("safe_pin_hash"), null) != null;
    }

    private boolean checkSafePin(String pin) {
        String salt = prefs().getString(T("safe_pin_salt"), T(""));
        String hash = prefs().getString(T("safe_pin_hash"), T(""));
        return hash.equals(hashPin(salt, pin));
    }

    private void saveSafePin(String pin) {
        String salt = Long.toHexString(System.nanoTime())
                + Long.toHexString(new java.util.Random().nextLong());
        prefs().edit()
                .putString(T("safe_pin_salt"), salt)
                .putString(T("safe_pin_hash"), hashPin(salt, pin))
                .apply();
    }

    private EditText pinInput(String hint) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setSingleLine(true);
        return input;
    }

    private void pinDialog(String title, String message, boolean confirm,
                           java.util.function.Consumer<String> onOk) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        wrap.setPadding(pad, dp(8), pad, 0);
        TextView msg = new TextView(this);
        msg.setText(message);
        msg.setTextSize(14.5f);
        wrap.addView(msg);
        EditText pin = pinInput(T("PIN (minimal 4 angka)"));
        wrap.addView(pin);
        EditText pin2 = confirm ? pinInput(T("Ulangi PIN")) : null;
        if (pin2 != null) wrap.addView(pin2);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton(T("OK"), (d, w) -> {
                    String value = pin.getText().toString().trim();
                    if (value.length() < 4) {
                        toast(T("PIN minimal 4 angka."));
                        return;
                    }
                    if (pin2 != null && !value.equals(pin2.getText().toString().trim())) {
                        toast(T("PIN tidak sama, coba lagi."));
                        return;
                    }
                    onOk.accept(value);
                })
                .setNegativeButton(T("Batal"), null)
                .show();
    }

    private void openSafeFolder() {
        if (!hasSafePin()) {
            pinDialog(T("Buat PIN Folder aman"),
                    T("File di Folder aman disimpan di penyimpanan internal aplikasi, ")
                            + T("tidak terlihat aplikasi lain, dan hanya bisa dibuka ")
                            + T("setelah memasukkan PIN ini. Ingat PIN-nya: bila lupa, ")
                            + T("isi Folder aman tidak bisa dibuka lagi."),
                    true, pin -> {
                        saveSafePin(pin);
                        safeUnlocked = true;
                        toast(T("PIN dibuat. Folder aman terbuka."));
                        showSafeFolder();
                    });
        } else if (!safeUnlocked) {
            pinDialog(T("Folder aman terkunci"), T("Masukkan PIN untuk membuka."),
                    false, pin -> {
                        if (checkSafePin(pin)) {
                            safeUnlocked = true;
                            showSafeFolder();
                        } else {
                            toast(T("PIN salah."));
                        }
                    });
        } else {
            showSafeFolder();
        }
    }

    private void showSafeFolder() {
        beginSubPage(T("Folder aman"));
        settingsInfoText(T("Isi folder ini ada di penyimpanan internal aplikasi ")
                + T("sehingga tidak terlihat aplikasi lain. PIN hanya menjaga ")
                + T("pintu masuk di FileBebas; file tidak dienkripsi."));
        LinearLayout actions = settingsCard();
        actions.addView(settingsRow(T("⬇"), T("Tambah dari Download"),
                T("Pindahkan file dari folder Download ke sini"),
                v -> pickFromDownloadToSafe()));
        addDivider(actions);
        actions.addView(settingsRow(T("🔑"), T("Ganti PIN"), T("Ubah PIN Folder aman"),
                v -> pinDialog(T("Masukkan PIN lama"), T("PIN saat ini:"), false, old -> {
                    if (!checkSafePin(old)) {
                        toast(T("PIN lama salah."));
                        return;
                    }
                    pinDialog(T("PIN baru"), T("Buat PIN baru:"), true, pin -> {
                        saveSafePin(pin);
                        toast(T("PIN diganti."));
                    });
                })));
        File[] files = safeDir().listFiles();
        if (files == null || files.length == 0) {
            settingsInfoText(T("Folder aman masih kosong. Tekan lama file di daftar ")
                    + T("file lalu pilih \"Pindahkan ke Folder aman\", atau tambah ")
                    + T("dari Download di atas."));
            return;
        }
        java.util.Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        LinearLayout card = settingsCard();
        for (int i = 0; i < files.length; i++) {
            final File f = files[i];
            if (i > 0) addDivider(card);
            String sub = f.isDirectory() ? T("Folder") : formatSize(f.length());
            card.addView(settingsRow(f.isDirectory() ? T("📁") : T("📄"), f.getName(), sub,
                    v -> safeFileOptions(f)));
        }
    }

    private void safeFileOptions(File f) {
        String[] options = {T("Keluarkan ke Download"), T("Hapus permanen")};
        new AlertDialog.Builder(this)
                .setTitle(f.getName())
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        runOp(T("Dikeluarkan ke Download: ") + f.getName(), () -> {
                            File dest = moveVerified(f,
                                    new File(SDCARD + T("/Download")));
                            return dest != null;
                        });
                        // runOp menyegarkan halaman utama; kembali ke Folder aman
                        settingsContent.postDelayed(this::showSafeFolder, 600);
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle(T("Hapus permanen?"))
                                .setMessage(f.getName()
                                        + T(" akan dihapus permanen dari Folder aman ")
                                        + T("dan tidak bisa dikembalikan."))
                                .setPositiveButton(T("Hapus"), (d2, w2) -> {
                                    boolean ok = deleteRecFile(f);
                                    toast(ok ? T("Terhapus: ") + f.getName()
                                            : T("Gagal menghapus."));
                                    showSafeFolder();
                                })
                                .setNegativeButton(T("Batal"), null)
                                .show();
                    }
                })
                .show();
    }

    private void pickFromDownloadToSafe() {
        File download = new File(SDCARD + T("/Download"));
        File[] files = download.listFiles();
        if (files == null || files.length == 0) {
            toast(T("Folder Download kosong atau belum bisa dibaca."));
            return;
        }
        java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        int n = Math.min(files.length, 100);
        String[] names = new String[n];
        for (int i = 0; i < n; i++) {
            names[i] = (files[i].isDirectory() ? T("📁 ") : T("📄 ")) + files[i].getName();
        }
        new AlertDialog.Builder(this)
                .setTitle(T("Pindahkan ke Folder aman"))
                .setItems(names, (d, which) -> {
                    final File src = files[which];
                    new Thread(() -> {
                        File dest = moveVerified(src, safeDir());
                        runOnUiThread(() -> {
                            toast(dest != null
                                    ? T("Dipindah ke Folder aman: ") + src.getName()
                                    : T("Gagal memindahkan; file asal tetap utuh."));
                            showSafeFolder();
                        });
                    }).start();
                })
                .setNegativeButton(T("Batal"), null)
                .show();
    }

    private void moveEntryToSafe(Entry e) {
        if (mode != MODE_NORMAL || e.path == null) {
            toast(T("Dari folder terbatas/izin, salin dulu ke Download, ")
                    + T("lalu pindahkan ke Folder aman dari sana."));
            return;
        }
        if (AdbShell.isProtectedRoot(e.path)) {
            toast(T("Folder ini dilindungi dan tidak bisa dipindahkan."));
            return;
        }
        Runnable doMove = () -> {
            final File src = new File(e.path);
            runOp(T("Dipindah ke Folder aman: ") + e.name,
                    () -> moveVerified(src, safeDir()) != null);
        };
        if (!hasSafePin()) {
            pinDialog(T("Buat PIN Folder aman"),
                    T("Buat PIN dulu agar Folder aman terlindungi."), true, pin -> {
                        saveSafePin(pin);
                        safeUnlocked = true;
                        doMove.run();
                    });
        } else if (!safeUnlocked) {
            pinDialog(T("Folder aman terkunci"),
                    T("Masukkan PIN untuk memindahkan file ke Folder aman."),
                    false, pin -> {
                        if (checkSafePin(pin)) {
                            safeUnlocked = true;
                            doMove.run();
                        } else {
                            toast(T("PIN salah, file tidak dipindahkan."));
                        }
                    });
        } else {
            doMove.run();
        }
    }

    // --- Daftar Berkas ---

    private View switchRow(String title, String subtitle, boolean checked,
                           java.util.function.Consumer<Boolean> onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(12), dp(4), dp(12));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(homeText(title, 16.5f, 0xFF111111, true));
        texts.addView(homeText(subtitle, 13.5f, 0xFF888888, false));
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((button, isChecked) -> onChange.accept(isChecked));
        row.addView(sw);
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        return row;
    }

    private void showListPrefs() {
        beginSubPage(T("Daftar Berkas"));
        LinearLayout card = settingsCard();
        card.addView(switchRow(T("Tampilkan file tersembunyi"),
                T("File/folder yang namanya diawali titik"),
                prefs().getBoolean(T("show_hidden"), true),
                v -> prefs().edit().putBoolean(T("show_hidden"), v).apply()));
        addDivider(card);
        card.addView(switchRow(T("Folder di atas"),
                T("Folder selalu ditampilkan sebelum file"),
                prefs().getBoolean(T("folders_first"), true),
                v -> prefs().edit().putBoolean(T("folders_first"), v).apply()));
        addDivider(card);
        String by = prefs().getString(T("sort_by"), T("nama"));
        String byLabel = T("tanggal").equals(by) ? T("Tanggal")
                : T("ukuran").equals(by) ? T("Ukuran") : T("Nama");
        card.addView(settingsRow(T("↕"), T("Urutan berdasarkan"), byLabel, v -> {
            String[] options = {T("Nama"), T("Tanggal"), T("Ukuran")};
            new AlertDialog.Builder(this)
                    .setTitle(T("Urutan berdasarkan"))
                    .setItems(options, (d, which) -> {
                        String value = which == 1 ? T("tanggal")
                                : which == 2 ? T("ukuran") : T("nama");
                        prefs().edit().putString(T("sort_by"), value).apply();
                        showListPrefs();
                    })
                    .show();
        }));
        addDivider(card);
        card.addView(switchRow(T("Urutan menurun"),
                T("Matikan untuk urutan menaik (A ke Z / kecil ke besar)"),
                prefs().getBoolean(T("sort_desc"), false),
                v -> prefs().edit().putBoolean(T("sort_desc"), v).apply()));
        settingsInfoText(T("Pengaturan ini langsung berlaku di daftar file ")
                + T("(mode biasa, ADB, dan kategori)."));
    }

    // --- Sampah ---

    private File trashDir() {
        File dir = new File(getFilesDir(), T("sampah"));
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private boolean moveToTrash(File src) {
        try {
            if (!src.exists()) return false;
            String id = System.currentTimeMillis() + T("_")
                    + Integer.toHexString(new java.util.Random().nextInt());
            File payloadDir = new File(trashDir(), id);
            if (!payloadDir.mkdirs()) return false;
            File moved = moveVerified(src, new File(payloadDir, T("isi")));
            if (moved == null) {
                deleteRecFile(payloadDir);
                return false;
            }
            JSONObject meta = new JSONObject();
            meta.put(T("name"), src.getName());
            meta.put(T("originalPath"), src.getAbsolutePath());
            meta.put(T("deletedAt"), System.currentTimeMillis());
            meta.put(T("isDir"), moved.isDirectory());
            try (FileWriter w = new FileWriter(new File(payloadDir, T("meta.json")))) {
                w.write(meta.toString());
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static class TrashItem {
        File payloadDir;
        File payload;
        String name;
        String originalPath;
        long deletedAt;
        boolean isDir;
    }

    private List<TrashItem> trashItems() {
        List<TrashItem> out = new ArrayList<>();
        File[] dirs = trashDir().listFiles();
        if (dirs == null) return out;
        for (File dir : dirs) {
            if (!dir.isDirectory()) continue;
            File metaFile = new File(dir, T("meta.json"));
            TrashItem item = new TrashItem();
            item.payloadDir = dir;
            try {
                String text = new String(Files.readAllBytes(metaFile.toPath()),
                        StandardCharsets.UTF_8);
                JSONObject meta = new JSONObject(text);
                item.name = meta.optString(T("name"), T(""));
                item.originalPath = meta.optString(T("originalPath"), T(""));
                item.deletedAt = meta.optLong(T("deletedAt"), 0);
                item.isDir = meta.optBoolean(T("isDir"), false);
            } catch (Exception e) {
                continue;
            }
            item.payload = new File(new File(dir, T("isi")), item.name);
            if (!item.payload.exists()) continue;
            out.add(item);
        }
        Collections.sort(out, (a, b) -> Long.compare(b.deletedAt, a.deletedAt));
        return out;
    }

    private void showTrash() {
        beginSubPage(T("Sampah"));
        List<TrashItem> items = trashItems();
        if (items.isEmpty()) {
            settingsInfoText(T("Sampah kosong. File yang Anda hapus di mode biasa ")
                    + T("masuk ke sini dulu dan bisa dipulihkan. Penghapusan di ")
                    + T("mode ADB/folder terbatas bersifat permanen (ada ")
                    + T("peringatan sebelum menghapus)."));
            return;
        }
        long total = 0;
        for (TrashItem item : items) total += Math.max(0, totalSize(item.payload));
        settingsInfoText(items.size() + T(" item • ") + formatBytes(total)
                + T(". Ketuk item untuk memulihkan atau menghapus permanen."));
        LinearLayout card = settingsCard();
        for (int i = 0; i < items.size(); i++) {
            final TrashItem item = items.get(i);
            if (i > 0) addDivider(card);
            String sub = T("Dari: ") + item.originalPath + T("\nDihapus: ")
                    + (item.deletedAt > 0
                            ? DATE_FORMAT.format(new Date(item.deletedAt)) : T("-"))
                    + (item.isDir ? T("") : T(" • ") + formatBytes(item.payload.length()));
            card.addView(settingsRow(item.isDir ? T("📁") : T("📄"), item.name, sub,
                    v -> trashItemOptions(item)));
        }
        LinearLayout actions = settingsCard();
        actions.addView(settingsRow(T("🗑"), T("Kosongkan sampah"),
                T("Hapus permanen semua isi Sampah"), v ->
                        new AlertDialog.Builder(this)
                                .setTitle(T("Kosongkan sampah?"))
                                .setMessage(items.size() + T(" item akan dihapus ")
                                        + T("permanen dan tidak bisa dipulihkan."))
                                .setPositiveButton(T("Kosongkan"), (d, w) -> {
                                    new Thread(() -> {
                                        for (TrashItem item : trashItems()) {
                                            deleteRecFile(item.payloadDir);
                                        }
                                        runOnUiThread(() -> {
                                            toast(T("Sampah dikosongkan."));
                                            showTrash();
                                        });
                                    }).start();
                                })
                                .setNegativeButton(T("Batal"), null)
                                .show()));
    }

    private void trashItemOptions(TrashItem item) {
        String[] options = {T("Pulihkan ke lokasi semula"), T("Pulihkan ke Download"),
                T("Hapus permanen")};
        new AlertDialog.Builder(this)
                .setTitle(item.name)
                .setItems(options, (d, which) -> {
                    if (which == 2) {
                        new AlertDialog.Builder(this)
                                .setTitle(T("Hapus permanen?"))
                                .setMessage(item.name + T(" akan dihapus permanen ")
                                        + T("dan tidak bisa dipulihkan."))
                                .setPositiveButton(T("Hapus"), (d2, w2) -> {
                                    new Thread(() -> {
                                        boolean ok = deleteRecFile(item.payloadDir);
                                        runOnUiThread(() -> {
                                            toast(ok ? T("Terhapus permanen: ") + item.name
                                                    : T("Gagal menghapus."));
                                            showTrash();
                                        });
                                    }).start();
                                })
                                .setNegativeButton(T("Batal"), null)
                                .show();
                        return;
                    }
                    final File destDir;
                    if (which == 0) {
                        File parent = new File(item.originalPath).getParentFile();
                        destDir = parent != null ? parent : new File(SDCARD + T("/Download"));
                    } else {
                        destDir = new File(SDCARD + T("/Download"));
                    }
                    new Thread(() -> {
                        File restored = moveVerified(item.payload, destDir);
                        boolean ok = restored != null;
                        if (ok) deleteRecFile(item.payloadDir);
                        final String restoredName = ok ? restored.getName() : null;
                        runOnUiThread(() -> {
                            toast(ok ? T("Dipulihkan: ") + restoredName
                                    + T(" ke ") + destDir.getAbsolutePath()
                                    : T("Gagal memulihkan; file tetap ada di Sampah. ")
                                            + T("Coba \"Pulihkan ke Download\"."));
                            showTrash();
                        });
                    }).start();
                })
                .show();
    }

    // --- Tema / Bahasa / Membagikan / Pribadi ---

    private void showThemePrefs() {
        beginSubPage(T("Tema"));
        String current = prefs().getString(T("theme_mode"), T("terang"));
        String[][] options = {
                {T("terang"), T("Terang"), T("Latar putih, teks gelap")},
                {T("gelap"), T("Gelap"), T("Latar gelap, teks terang")},
                {T("sistem"), T("Sistem"), T("Mengikuti tema HP")}};
        LinearLayout card = settingsCard();
        for (int i = 0; i < options.length; i++) {
            final String value = options[i][0];
            if (i > 0) addDivider(card);
            String mark = value.equals(current) ? T("✓ ") : T("");
            card.addView(settingsRow(T("☾"), mark + options[i][1], options[i][2], v -> {
                if (!value.equals(prefs().getString(T("theme_mode"), T("terang")))) {
                    prefs().edit().putString(T("theme_mode"), value).apply();
                    selectionMode = false;
                    selectedEntries.clear();
                    buildUi();
                    showThemePrefs();
                }
            }));
        }
        settingsInfoText(T("Tema berlaku di halaman utama, daftar file, dan ")
                + T("Pengaturan. Dialog bawaan Android mengikuti tema sistem HP."));
    }

    private void showLanguage() {
        beginSubPage(T("Bahasa"));
        LinearLayout card = settingsCard();
        card.addView(settingsRow(T("🌐"),
                (Lang.english ? "" : "✓ ") + T("Bahasa Indonesia"),
                Lang.english ? T("Pilih bahasa aplikasi")
                        : T("Bahasa yang dipakai saat ini"),
                v -> setLanguage(false)));
        addDivider(card);
        card.addView(settingsRow(T("🌐"),
                (Lang.english ? "✓ " : "") + "English",
                Lang.english ? T("Bahasa yang dipakai saat ini")
                        : T("Pilih bahasa aplikasi"),
                v -> setLanguage(true)));
        settingsInfoText(T("Bahasa langsung berlaku tanpa restart aplikasi."));
    }

    private void setLanguage(boolean useEnglish) {
        if (Lang.english == useEnglish) return;
        Lang.save(this, useEnglish);
        selectionMode = false;
        selectedEntries.clear();
        virtualTitle = null;
        buildUi();
        showSettings();
        showLanguage();
    }

    private void shareAppLink() {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(T("text/plain"));
        intent.putExtra(Intent.EXTRA_SUBJECT, T("FileBebas — File Manager Android"));
        intent.putExtra(Intent.EXTRA_TEXT,
                T("FileBebas, file manager Android tanpa root dengan mode ADB ")
                        + T("Langsung untuk membuka Android/data & Android/obb:\n")
                        + T("https://github.com/dumyryzen203/File-Manager-Android"));
        try {
            startActivity(Intent.createChooser(intent, T("Bagikan FileBebas")));
        } catch (Exception e) {
            toast(T("Tidak ada aplikasi untuk membagikan tautan ini."));
        }
    }

    private void showPrivacy() {
        beginSubPage(T("Pribadi"));
        settingsInfoText(T("Kebijakan Privasi FileBebas\n\n")
                + T("• Semua file Anda tetap di HP ini. FileBebas tidak mengunggah ")
                + T("file, daftar file, atau data pribadi ke server mana pun.\n\n")
                + T("• Mode ADB Langsung hanya menghubungi Wireless Debugging di ")
                + T("HP ini sendiri (jaringan lokal), setelah Anda menyalakannya ")
                + T("dan memasukkan kode pairing.\n\n")
                + T("• Satu-satunya koneksi internet keluar adalah memeriksa dan ")
                + T("mengunduh pembaruan aplikasi dari GitHub ")
                + T("(github.com/dumyryzen203/File-Manager-Android) saat Anda menekan ")
                + T("Periksa pembaruan, atau pemeriksaan otomatis maksimal ")
                + T("sekali sehari.\n\n")
                + T("• Tidak ada iklan, pelacakan, analitik, atau akun. PIN Folder ")
                + T("aman disimpan sebagai hash di HP, bukan teks polos.\n\n")
                + T("• Folder aman dan Sampah berada di penyimpanan internal ")
                + T("aplikasi dan ikut terhapus bila aplikasi di-uninstall."));
    }

}
