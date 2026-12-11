package com.xiuyi.studio;

import android.app.Activity;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.MediaStore;
import android.util.LruCache;
import android.view.Gravity;
import android.view.DragEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

public final class StudioActivity extends Activity {
    private static final int ZIP = 41, PHONE = 42, EXPORT = 43, LIBRARY_PHONE = 44;
    private static final String[] TYPES = {"全部", "图片", "视频", "动图"};
    private static final int BLUE = 0xff456bff;
    private static final int DARK = 0xff0f172a;
    private static final int MAX_IMAGE_DIMENSION = 4096;

    private enum Tool {
        CROP("图片裁剪", 1, "crop"), SIZE("调整尺寸", 1, "size"),
        FRAME("视频截帧", 2, "frame"), TRIM("视频裁剪", 2, "trim"),
        STEP("逐帧查看", 3, "layers"), GIF("提取单帧", 3, "image");

        final String name, icon;
        final int category;
        Tool(String name, int category, String icon) { this.name = name; this.category = category; this.icon = icon; }
    }

    private record ImportRecord(File folder, String title, List<StudioMedia.Item> items,
                                List<String> groups, JSONObject details) {
        JSONObject details(StudioMedia.Item item) {
            JSONObject saved = details.optJSONObject(folder == null ? item.file().getAbsolutePath() : item.file().getName());
            return saved == null ? new JSONObject() : saved;
        }
    }
    private record ExportRequest(List<File> files, boolean zip) {}
    private static final class Job {
        final String name;
        final File file;
        boolean pending;
        boolean failed;
        Job(String name, File file, boolean pending) { this.name = name; this.file = file; this.pending = pending; }
    }
    @FunctionalInterface private interface Process { void write(File result) throws Exception; }
    @FunctionalInterface private interface ImageEdit { Bitmap apply(Bitmap image) throws IOException; }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService thumbnails = Executors.newFixedThreadPool(2);
    private record CoverKey(File file, int size) {}
    private final LruCache<CoverKey, Bitmap> covers = new LruCache<>(12 * 1024 * 1024) {
        @Override protected int sizeOf(CoverKey key, Bitmap image) { return image.getByteCount(); }
    };
    private final List<ImportRecord> records = new ArrayList<>();
    private final List<Job> jobs = new ArrayList<>();
    private File library, outputs;
    private LinearLayout page;
    private LinearLayout body;
    private Runnable back;
    private VideoView playing;
    private Animatable animated;
    private Dialog previewDialog;
    private Tool phoneTool;
    private ExportRequest exportRequest;
    private int background, surface, ink, muted, hint, pale, line, accent, track;
    private final android.util.SparseArray<android.graphics.Typeface> fonts = new android.util.SparseArray<>();
    private android.graphics.fonts.Font fontSource;
    private boolean dark, importing, queueOpen, updatingGroups;
    private String libraryImportGroup = "";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        library = new File(getFilesDir(), "imports");
        outputs = new File(getFilesDir(), "outputs");
        if (state != null) {
            libraryImportGroup = state.getString("libraryImportGroup", "");
            String name = state.getString("phoneTool");
            if (name != null) phoneTool = Tool.valueOf(name);
            ArrayList<String> names = state.getStringArrayList("export");
            if (names != null) {
                List<File> files = new ArrayList<>();
                for (String file : names) files.add(new File(outputs, file));
                exportRequest = new ExportRequest(files, state.getBoolean("zip"));
            }
        }
        readLibrary();
        for (File file : files(outputs)) {
            if (file.isFile() && !file.getName().startsWith(".")) {
                String name = file.getName();
                int separator = name.indexOf('-');
                jobs.add(new Job(separator < 0 ? name : name.substring(0, separator), file, false));
            }
        }
        jobs.sort(Comparator.comparingLong((Job job) -> job.file.lastModified()).reversed());
        if (Intent.ACTION_VIEW.equals(getIntent().getAction()) && getIntent().getData() != null)
            importZip(getIntent().getData());
        else showHome();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("libraryImportGroup", libraryImportGroup);
        if (phoneTool != null) state.putString("phoneTool", phoneTool.name());
        if (exportRequest != null) {
            ArrayList<String> names = new ArrayList<>();
            for (File file : exportRequest.files) names.add(file.getName());
            state.putStringArrayList("export", names);
            state.putBoolean("zip", exportRequest.zip);
        }
    }

    private void colors(boolean darkPlayer) {
        dark = darkPlayer || (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        background = dark ? 0xff0d1320 : 0xfff4f6fa;
        surface = dark ? 0xff1a2436 : Color.WHITE;
        ink = dark ? 0xfff3f6ff : DARK;
        muted = dark ? 0xffbec9dc : 0xff536176;
        hint = dark ? 0xff95a6c1 : 0xff738198;
        accent = dark ? 0xff708cff : BLUE;
        pale = dark ? 0xff24345c : 0xffe7edff;
        track = dark ? 0xff222e42 : 0xffe9edf4;
        line = dark ? 0xff303e55 : 0xffdce2ed;
    }

    private void screen(String title, Runnable goBack, String action, Runnable onAction, int tab, boolean scrolling) {
        screen(title, goBack, action, onAction, tab, scrolling, false);
    }

    private void screen(String title, Runnable goBack, String action, Runnable onAction,
                        int tab, boolean scrolling, boolean darkPlayer) {
        previewDialog = null;
        stopPreview();
        back = goBack;
        queueOpen = tab == 2;
        colors(darkPlayer);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(background);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            page.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        setContentView(page);
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0
                : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout header = row();
        header.setPadding(dp(18), 0, dp(18), 0);
        page.addView(header, new LinearLayout.LayoutParams(-1, dp(60)));
        if (goBack != null) {
            header.addView(iconButton(R.drawable.extract_back, "返回", goBack),
                    new LinearLayout.LayoutParams(dp(36), dp(44)));
        }
        TextView heading = label(title, goBack == null ? 26 : 19, ink, true);
        heading.setTypeface(componentFont(goBack == null ? 800 : 750));
        heading.setSingleLine(true);
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        if (onAction != null) {
            if ("⚙".equals(action)) {
                header.addView(iconButton(R.drawable.settings, "设置", onAction),
                        new LinearLayout.LayoutParams(dp(44), dp(44)));
            } else header.addView(button(action, false, onAction), new LinearLayout.LayoutParams(-2, dp(44)));
        }
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(8), dp(16), dp(16));
        if (scrolling) {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.addView(body);
            page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        } else page.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        if (tab >= 0) {
            LinearLayout nav = row();
            nav.setBackground(outline(surface, 0));
            nav.setPadding(0, dp(7), 0, dp(7));
            String[] labels = {"素材库", "首页", "处理队列"};
            int[] icons = {tab == 0 ? R.drawable.blue_star_filled : R.drawable.blue_star,
                    tab == 1 ? R.drawable.blue_home_filled : R.drawable.blue_home, 0};
            Runnable[] taps = {() -> showLibrary(null), this::showHome, this::showQueue};
            for (int i = 0; i < labels.length; i++) {
                LinearLayout item = new LinearLayout(this);
                item.setOrientation(LinearLayout.VERTICAL);
                item.setGravity(Gravity.CENTER);
                int color = i == tab ? accent : muted;
                item.addView(icons[i] == 0 ? new Glyph("layers", color) : icon(icons[i], color),
                        new LinearLayout.LayoutParams(dp(24), dp(24)));
                TextView caption = label(labels[i], 12, color, i == tab);
                caption.setGravity(Gravity.CENTER);
                caption.setPadding(0, dp(3), 0, 0);
                item.addView(caption);
                if (i == tab) {
                    item.setBackground(new android.graphics.drawable.InsetDrawable(shape(pale, 16),
                            dp(12), 0, dp(12), 0));
                }
                item.setContentDescription(labels[i] + "导航");
                item.setOnClickListener(v -> taps[nav.indexOfChild(v)].run());
                pressFeedback(item);
                nav.addView(item, new LinearLayout.LayoutParams(0, -1, 1));
            }
            page.addView(nav, new LinearLayout.LayoutParams(-1, dp(68)));
        }
        page.requestApplyInsets();
    }

    private void showHome() {
        screen("咻咿素材", null, "⚙", this::showSettings, 1, true);
        FrameLayout hero = new FrameLayout(this);
        hero.setBackground(shape(dark ? pale : 0xffedf2ff, 16));
        hero.setClipToOutline(true);
        hero.addView(new View(this) {
            final Paint paint = new Paint();
            @Override protected void onDraw(Canvas canvas) {
                paint.setColor(dark ? 0xff30426d : 0xffd7e2ff);
                for (int x = 0; x < getWidth(); x += dp(16)) canvas.drawLine(x, 0, x, getHeight(), paint);
                for (int y = 0; y < getHeight(); y += dp(16)) canvas.drawLine(0, y, getWidth(), y, paint);
            }
        }, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout banner = row();
        banner.setPadding(dp(18), dp(8), dp(6), dp(8));
        TextView title = label("Xiuyi\nStudio", 35, accent, true);
        title.setTypeface(new android.graphics.Typeface.Builder(getAssets(), "Manrope.ttf")
                .setFontVariationSettings("'wght' 800").setWeight(800).build());
        title.setLetterSpacing(-0.037f);
        title.setMaxLines(2);
        title.setAutoSizeTextTypeUniformWithConfiguration(24, 35, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        banner.addView(title, new LinearLayout.LayoutParams(0, dp(94), 1));
        ImageView rabbit = new ImageView(this);
        rabbit.setImageResource(R.drawable.home_rabbit);
        rabbit.setScaleType(ImageView.ScaleType.FIT_CENTER);
        banner.addView(rabbit, new LinearLayout.LayoutParams(dp(119), -1));
        hero.addView(banner, new FrameLayout.LayoutParams(-1, -1));
        body.addView(hero, new LinearLayout.LayoutParams(-1, dp(176)));
        for (int kind = 1; kind <= 3; kind++) {
            section(TYPES[kind]);
            LinearLayout cards = row();
            for (Tool tool : Tool.values()) if (tool.category == kind) {
                LinearLayout tile = row();
                tile.setPadding(dp(10), 0, dp(10), 0);
                tile.addView(iconBadge(tool.icon, 34), new LinearLayout.LayoutParams(dp(34), dp(34)));
                TextView name = label(tool.name, 14, ink, true);
                name.setSingleLine(true);
                name.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
                LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, dp(34), 1);
                nameParams.leftMargin = dp(8);
                name.setGravity(Gravity.CENTER_VERTICAL);
                tile.addView(name, nameParams);
                tile.addView(icon(R.drawable.home_arrow, accent), new LinearLayout.LayoutParams(dp(14), dp(14)));
                tile.setBackground(outline(surface, 15));
                tile.setOnClickListener(v -> chooseSource(tool));
                pressFeedback(tile);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(70), 1);
                if (cards.getChildCount() > 0) params.leftMargin = dp(8);
                cards.addView(tile, params);
            }
            body.addView(cards);
        }
    }

    private void showSettings() {
        showSettings(this::showHome);
    }

    private void showSettings(Runnable returnTo) {
        screen("设置", returnTo, null, null, -1, true);
        section("存储");
        LinearLayout settings = new LinearLayout(this);
        settings.setOrientation(LinearLayout.VERTICAL);
        settings.setBackground(outline(surface, 16));
        settings.setClipToOutline(true);
        body.addView(settings);
        settings.addView(componentRow("素材库", "导入的图片、视频和动图保存在本机", "folder", null));
        View divider = new View(this);
        divider.setBackgroundColor(line);
        LinearLayout.LayoutParams separator = new LinearLayout.LayoutParams(-1, dp(1));
        separator.leftMargin = dp(65);
        settings.addView(divider, separator);
        settings.addView(componentRow("清理临时文件", "清除从手机选取的临时素材", "storage", () -> {
            for (File file : files(new File(getCacheDir(), "phone"))) file.delete();
            toast("临时文件已清理");
        }));
    }

    private void chooseSource(Tool tool) {
        Dialog dialog = new Dialog(this);
        LinearLayout sheet = dialogContent("选择" + TYPES[tool.category]);
        card(sheet, "从素材库选择", "", "folder", () -> { dialog.dismiss(); showLibrary(tool); });
        card(sheet, "从手机导入", "", "phone", () -> { dialog.dismiss(); pickPhone(tool); });
        addDialogCancel(sheet, dialog);
        showPanel(dialog, sheet, true);
    }

    private void readLibrary() {
        records.clear();
        for (File folder : files(library)) {
            if (!folder.isDirectory() || folder.getName().startsWith(".")) continue;
            try {
                File[] children = files(folder);
                Arrays.sort(children, Comparator.comparing(File::getName));
                List<StudioMedia.Item> items = new ArrayList<>();
                for (File file : children) {
                    int dot = file.getName().indexOf('.');
                    if (dot >= 0 && StudioMedia.mediaName(file.getName()))
                        items.add(new StudioMedia.Item(file, file.getName().substring(dot + 1)));
                }
                String title = new String(Files.readAllBytes(new File(folder, "name.txt").toPath()), java.nio.charset.StandardCharsets.UTF_8);
                JSONObject index = new JSONObject();
                File indexFile = new File(folder, "index.json");
                if (indexFile.isFile()) {
                    try { index = new JSONObject(new String(Files.readAllBytes(indexFile.toPath()), java.nio.charset.StandardCharsets.UTF_8)); }
                    catch (org.json.JSONException ignored) { }
                }
                List<String> groups = new ArrayList<>();
                JSONArray names = index.optJSONArray("groups");
                for (int i = 0; names != null && i < names.length(); i++) groups.add(names.optString(i));
                JSONObject details = index.optJSONObject("items");
                if (!items.isEmpty()) records.add(new ImportRecord(folder, title, items, groups,
                        details == null ? new JSONObject() : details));
            } catch (IOException ignored) { }
        }
        records.sort(Comparator.comparingLong((ImportRecord record) -> record.folder.lastModified()).reversed());
    }

    private void showLibrary(Tool tool) {
        showLibrary(tool, tool == null ? 0 : tool.category, null, "");
    }

    private void showLibrary(Tool tool, int category, String initialGroup, String initialQuery) {
        showRecord(libraryRecord(tool), tool, category, initialGroup, initialQuery);
    }

    private ImportRecord libraryRecord(Tool tool) {
        JSONObject details = new JSONObject();
        HashSet<String> hashes = new HashSet<>();
        List<StudioMedia.Item> items = new ArrayList<>();
        for (ImportRecord record : records) {
            for (StudioMedia.Item item : record.items) {
                JSONObject saved = record.details(item);
                String hash = saved.optString("hash");
                if (!hash.isEmpty() && !hashes.add(hash)) continue;
                items.add(item);
                try { details.put(item.file().getAbsolutePath(), saved); } catch (org.json.JSONException ignored) {}
            }
        }
        java.util.HashMap<String, Integer> ranks = new java.util.HashMap<>();
        try {
            JSONArray order = new JSONArray(getPreferences(MODE_PRIVATE).getString("library_item_order", "[]"));
            for (int i = 0; i < order.length(); i++) ranks.put(order.getString(i), i);
        } catch (org.json.JSONException ignored) {}
        items.sort(Comparator.comparingInt(item -> ranks.getOrDefault(item.file().getAbsolutePath(), Integer.MAX_VALUE)));
        return new ImportRecord(null, tool == null ? "素材库" : "选择" + TYPES[tool.category],
                items, libraryGroups(), details);
    }

    private void showRecord(ImportRecord record, Tool tool, int category, String initialGroup, String initialQuery) {
        screen(record.title, tool == null ? null : this::showHome, null, null, tool == null ? 0 : -1, false);
        page.setFocusableInTouchMode(true);
        String[] group = {initialGroup};
        int[] type = {category};
        EditText search = new EditText(this);
        boolean[] selecting = {false};
        LinkedHashSet<StudioMedia.Item> selected = new LinkedHashSet<>();
        LinearLayout selectionBar = row();
        Button selectAll = button("全选", false, null);
        Button multiselect = button("多选", false, null);
        if (tool == null) {
            LinearLayout header = (LinearLayout) page.getChildAt(0);
            header.setPadding(dp(20), 0, dp(20), 0);
            header.getLayoutParams().height = dp(54);
            TextView title = (TextView) header.getChildAt(0);
            title.setTextSize(26);
            title.setTypeface(componentFont(800));
            header.addView(multiselect, new LinearLayout.LayoutParams(dp(68), dp(44)));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(68), dp(44));
            p.leftMargin = dp(8);
            Button add = button(importing ? "导入中…" : "导入", false, () -> showLibraryImport(group[0]));
            multiselect.setTypeface(componentFont(700));
            add.setTypeface(componentFont(700));
            header.addView(add, p);
            ImageView settings = iconButton(R.drawable.settings, "设置", () -> showSettings(() ->
                    showLibrary(null, type[0], group[0], search.getText().toString())));
            header.addView(settings, new LinearLayout.LayoutParams(dp(44), dp(44)));
            body.setPadding(dp(20), 0, dp(20), 0);
        }
        java.util.HashMap<String, Integer> totals = new java.util.HashMap<>();
        for (StudioMedia.Item item : record.items) {
            if (tool == null || item.category() == tool.category)
                totals.merge(record.details(item).optString("group"), 1, Integer::sum);
        }
        android.widget.HorizontalScrollView groups = new android.widget.HorizontalScrollView(this);
        groups.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = row();
        groups.addView(chips);
        LinearLayout groupRow = row();
        groupRow.addView(groups, new LinearLayout.LayoutParams(0, -1, 1));
        if (tool == null) {
            ImageView manage = iconButton(R.drawable.library_folder, "管理分组",
                    () -> {
                        if (!importing && !updatingGroups) showGroupManager(group,
                                () -> showLibrary(null, type[0], group[0], search.getText().toString()));
                    });
            groupRow.addView(manage, new LinearLayout.LayoutParams(dp(44), -1));
        }
        body.addView(groupRow, new LinearLayout.LayoutParams(-1, dp(42)));

        styleField(search, "搜索作品标题或文件名");
        search.setText(initialQuery);
        Drawable searchIcon = getDrawable(R.drawable.search).mutate();
        searchIcon.setTint(muted);
        searchIcon.setBounds(0, 0, dp(18), dp(18));
        search.setCompoundDrawablesRelative(searchIcon, null, null, null);
        search.setCompoundDrawablePadding(dp(8));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, dp(42));
        searchParams.setMargins(0, dp(8), 0, 0);
        body.addView(search, searchParams);
        Button[] tabs = new Button[TYPES.length];
        if (tool == null) {
            LinearLayout filters = row();
            filters.setPadding(dp(3), dp(3), dp(3), dp(3));
            filters.setBackground(shape(track, 10));
            for (int value : new int[]{0, 1, 3, 2}) {
                tabs[value] = button(TYPES[value], value == category, null);
                tabs[value].setTypeface(componentFont(700));
                tabs[value].setSingleLine(true);
                tabs[value].setPadding(0, 0, 0, 0);
                tabs[value].setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
                filters.addView(tabs[value], new LinearLayout.LayoutParams(0, -1, 1));
            }
            LinearLayout.LayoutParams filterParams = new LinearLayout.LayoutParams(-1, dp(44));
            filterParams.topMargin = dp(8);
            body.addView(filters, filterParams);
        }
        List<StudioMedia.Item> visible = new ArrayList<>();
        GridView grid = new GridView(this);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(dp(6));
        grid.setVerticalSpacing(dp(8));
        grid.setPadding(0, dp(tool == null ? 20 : 8), 0, 0);
        grid.setClipToPadding(false);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        LibraryDrag drag = new LibraryDrag(grid, record.items, visible);
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return visible.size(); }
            @Override public Object getItem(int index) { return visible.get(index); }
            @Override public long getItemId(int index) { return index; }
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                FrameLayout tile = recycled instanceof FrameLayout ? (FrameLayout) recycled : new FrameLayout(StudioActivity.this);
                int size = Math.max(dp(62), grid.getColumnWidth());
                ViewGroup.LayoutParams lp = tile.getLayoutParams();
                if (lp == null) tile.setLayoutParams(new GridView.LayoutParams(-1, size));
                else if (lp.height != size) { lp.height = size; tile.setLayoutParams(lp); }
                if (tile.getChildCount() == 0) {
                    tile.setBackground(shape(pale, 9));
                    tile.setClipToOutline(true);
                    ImageView image = new ImageView(StudioActivity.this);
                    image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    tile.addView(image, new FrameLayout.LayoutParams(-1, -1));
                    TextView badge = label("", 10, Color.WHITE, true);
                    badge.setBackground(shape(DARK, 6));
                    badge.setPadding(dp(5), dp(2), dp(5), dp(2));
                    FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
                    params.setMargins(dp(5), 0, 0, dp(5));
                    tile.addView(badge, params);
                    TextView selectedMark = label("", 14, Color.WHITE, true);
                    selectedMark.setGravity(Gravity.CENTER);
                    FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP | Gravity.END);
                    corner.setMargins(0, dp(6), dp(6), 0);
                    tile.addView(selectedMark, corner);
                }
                StudioMedia.Item item = visible.get(position);
                tile.setAlpha(item.equals(drag.moving) ? 0.4f : 1f);
                TextView badge = (TextView) tile.getChildAt(1);
                badge.setText(item.category() == StudioMedia.VIDEO ? "视频" : "动图");
                badge.setBackground(shape(item.category() == StudioMedia.VIDEO ? DARK : BLUE, 6));
                badge.setVisibility(item.category() == 1 ? View.GONE : View.VISIBLE);
                boolean checked = selected.contains(item);
                TextView mark = (TextView) tile.getChildAt(2);
                mark.setText(checked ? "✓" : "○");
                mark.setBackground(shape(checked ? accent : 0xc40f172a, 13));
                mark.setVisibility(selecting[0] ? View.VISIBLE : View.GONE);
                tile.setContentDescription((checked ? "已选 " : "") + TYPES[item.category()] + " " + (position + 1));
                requestCover((ImageView) tile.getChildAt(0), item, size);
                return tile;
            }
        });
        Runnable returnToGrid = () -> showLibrary(tool, type[0], group[0], search.getText().toString());
        Runnable refreshSelection = () -> {
            if (tool == null) back = selecting[0] ? multiselect::performClick : null;
            multiselect.setText(selecting[0] ? "已选 " + selected.size() : "多选");
            selectionBar.setVisibility(selecting[0] ? View.VISIBLE : View.GONE);
            boolean allSelected = !visible.isEmpty() && selected.containsAll(visible);
            selectAll.setText(allSelected ? "取消全选" : "全选");
            selectAll.setEnabled(!visible.isEmpty());
            for (int i = 1; i < selectionBar.getChildCount(); i++) selectionBar.getChildAt(i).setEnabled(!selected.isEmpty());
            ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
        };
        if (tool == null) {
            multiselect.setOnClickListener(v -> {
                selecting[0] = !selecting[0];
                if (!selecting[0]) selected.clear();
                refreshSelection.run();
            });
            grid.setOnItemLongClickListener((parent, view, position, id) -> {
                if (selecting[0] || importing || drag.moving != null) return false;
                StudioMedia.Item item = visible.get(position);
                boolean showAll = visible.size() < 2;
                if (showAll && (type[0] != StudioMedia.VIDEO
                        || record.items.stream().noneMatch(other -> !other.equals(item)
                        && matchesLibraryItem(record, other, group[0], search.getText().toString().trim().toLowerCase(Locale.ROOT))))) return false;
                getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .hideSoftInputFromWindow(search.getWindowToken(), 0);
                page.requestFocus();
                drag.moving = item;
                if (!view.startDragAndDrop(null, new View.DragShadowBuilder(view), item, 0)) {
                    drag.moving = null;
                    return false;
                }
                view.setAlpha(0.4f);
                if (showAll) tabs[0].performClick();
                return true;
            });
            grid.setOnDragListener((view, event) -> drag.handle(event));
            selectAll.setOnClickListener(v -> {
                if (selected.containsAll(visible)) selected.removeAll(visible);
                else selected.addAll(visible);
                refreshSelection.run();
            });
        }
        grid.setOnItemClickListener((parent, view, index, id) -> {
            android.view.inputmethod.InputMethodManager keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(search.getWindowToken(), 0);
            if (selecting[0]) {
                StudioMedia.Item item = visible.get(index);
                if (!selected.add(item)) selected.remove(item);
                refreshSelection.run();
            } else if (tool == null) showPreview(new ArrayList<>(visible), index, returnToGrid, false);
            else edit(tool, visible.get(index), returnToGrid);
        });
        body.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        if (tool == null) {
            selectionBar.addView(selectAll, new LinearLayout.LayoutParams(0, dp(42), 1.4f));
            addSelectionAction(selectionBar, "分享", () -> shareLibraryItems(new ArrayList<>(selected)));
            addSelectionAction(selectionBar, "保存", () -> saveLibraryItems(new ArrayList<>(selected)));
            addSelectionAction(selectionBar, "分组", () -> chooseLibraryGroup("移到分组", record.groups, group[0],
                    "确认移动", chosen -> moveLibraryItems(new ArrayList<>(selected), chosen, returnToGrid)));
            addSelectionAction(selectionBar, "删除", () -> deleteLibraryItems(new ArrayList<>(selected), returnToGrid));
            body.addView(selectionBar);
        }
        TextView empty = label("没有符合条件的素材", 13, muted, false);
        empty.setGravity(Gravity.CENTER);
        body.addView(empty, body.indexOfChild(grid), new LinearLayout.LayoutParams(-1, dp(70)));
        Runnable render = () -> {
            visible.clear();
            int[] counts = new int[TYPES.length];
            String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            for (StudioMedia.Item item : record.items) {
                if (!matchesLibraryItem(record, item, group[0], query)) continue;
                counts[0]++;
                counts[item.category()]++;
                if (type[0] == 0 || type[0] == item.category()) visible.add(item);
            }
            if (tool == null) for (int i = 0; i < tabs.length; i++) {
                tabs[i].setText(TYPES[i] + " " + counts[i]);
                styleLibraryFilter(tabs[i], type[0] == i, Color.TRANSPARENT, 8);
            }
            refreshSelection.run();
            grid.setSelection(0);
            empty.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
        };
        if (tool == null) for (int i = 0; i < tabs.length; i++) {
            int value = i;
            tabs[i].setOnClickListener(v -> { type[0] = value; render.run(); });
        }
        List<String> names = new ArrayList<>();
        names.add(null);
        names.addAll(record.groups);
        names.add("");
        for (String name : names) {
            String title = name == null ? "全部收藏" : name.isEmpty() ? "未分组" : name;
            int count = name == null ? totals.values().stream().mapToInt(Integer::intValue).sum() : totals.getOrDefault(name, 0);
            Button chip = button(title + " " + count, false, null);
            chip.setSingleLine(true);
            chip.setMaxWidth(dp(156));
            chip.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            chip.setPadding(dp(13), 0, dp(13), 0);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(34));
            params.rightMargin = dp(6);
            chips.addView(chip, params);
            styleLibraryFilter(chip, java.util.Objects.equals(name, group[0]), track, 18);
            chip.setOnClickListener(v -> {
                group[0] = name;
                for (int i = 0; i < chips.getChildCount(); i++) {
                    Button candidate = (Button) chips.getChildAt(i);
                    styleLibraryFilter(candidate, candidate == chip, track, 18);
                }
                render.run();
            });
        }
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable text) { render.run(); }
        });
        page.requestFocus();
        render.run();
    }

    private boolean matchesLibraryItem(ImportRecord record, StudioMedia.Item item, String group, String query) {
        JSONObject details = record.details(item);
        return (group == null || group.equals(details.optString("group")))
                && (query.isEmpty() || details.optString("search").contains(query));
    }

    private final class LibraryDrag {
        final GridView grid;
        final List<StudioMedia.Item> all, visible;
        final Runnable autoScroll = this::scroll;
        StudioMedia.Item moving;
        View highlight;
        float x, y;

        LibraryDrag(GridView grid, List<StudioMedia.Item> all, List<StudioMedia.Item> visible) {
            this.grid = grid;
            this.all = all;
            this.visible = visible;
        }

        boolean handle(DragEvent event) {
            if (moving == null || event.getLocalState() != moving) return false;
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_LOCATION -> {
                    x = event.getX();
                    y = event.getY();
                    markDrop();
                    grid.removeCallbacks(autoScroll);
                    grid.postOnAnimation(autoScroll);
                }
                case DragEvent.ACTION_DROP -> {
                    int from = visible.indexOf(moving);
                    int to = grid.pointToPosition((int) event.getX(), (int) event.getY());
                    if (from < 0 || to < 0 || to >= visible.size()) return false;
                    if (from != to) {
                        visible.add(to, visible.remove(from));
                        HashSet<StudioMedia.Item> reordered = new HashSet<>(visible);
                        JSONArray order = new JSONArray();
                        int next = 0;
                        for (int i = 0; i < all.size(); i++) {
                            if (reordered.contains(all.get(i))) all.set(i, visible.get(next++));
                            order.put(all.get(i).file().getAbsolutePath());
                        }
                        getPreferences(MODE_PRIVATE).edit().putString("library_item_order", order.toString()).apply();
                    }
                }
                case DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> {
                    grid.removeCallbacks(autoScroll);
                    if (highlight != null) highlight.setForeground(null);
                    highlight = null;
                    if (event.getAction() == DragEvent.ACTION_DRAG_ENDED) {
                        moving = null;
                        ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
                    }
                }
            }
            return true;
        }

        void markDrop() {
            View target = grid.getChildAt(grid.pointToPosition((int) x, (int) y) - grid.getFirstVisiblePosition());
            if (target == highlight) return;
            if (highlight != null) highlight.setForeground(null);
            highlight = target;
            if (target != null) {
                GradientDrawable border = shape(Color.TRANSPARENT, 9);
                border.setStroke(dp(2), accent);
                target.setForeground(border);
            }
        }

        void scroll() {
            int direction = y < dp(48) ? -1 : y > grid.getHeight() - dp(48) ? 1 : 0;
            if (moving == null || !grid.isAttachedToWindow() || direction == 0 || !grid.canScrollList(direction)) return;
            grid.scrollListBy(direction * dp(8));
            markDrop();
            grid.postOnAnimation(autoScroll);
        }
    }

    private void styleRecordFilter(Button button, boolean selected) {
        button.setSelected(selected);
        button.setBackground(shape(selected ? accent : pale, 12));
        button.setTextColor(selected ? Color.WHITE : accent);
    }

    private void styleLibraryFilter(Button button, boolean selected, int idle, int radius) {
        button.setSelected(selected);
        button.setBackground(shape(selected ? accent : idle, radius));
        button.setTextColor(selected ? Color.WHITE : muted);
    }

    private void addSelectionAction(LinearLayout bar, String title, Runnable action) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(42), 1);
        if (bar.getChildCount() > 0) params.leftMargin = dp(4);
        bar.addView(button(title, false, action), params);
    }

    private void shareLibraryItems(List<StudioMedia.Item> items) {
        if (items.isEmpty()) return;
        ArrayList<Uri> uris = new ArrayList<>();
        boolean videos = false, images = false;
        for (StudioMedia.Item item : items) {
            uris.add(androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".share", item.file()));
            videos |= item.category() == StudioMedia.VIDEO;
            images |= item.category() != StudioMedia.VIDEO;
        }
        String type = videos && images ? "*/*" : videos ? "video/*" : "image/*";
        Intent share = new Intent(uris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE)
                .setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (uris.size() == 1) share.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        else share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        android.content.ClipData clips = android.content.ClipData.newRawUri("素材", uris.get(0));
        for (int i = 1; i < uris.size(); i++) clips.addItem(new android.content.ClipData.Item(uris.get(i)));
        share.setClipData(clips);
        startActivity(Intent.createChooser(share, "分享素材"));
    }

    private void saveLibraryItems(List<StudioMedia.Item> items) {
        if (items.isEmpty()) return;
        toast("正在保存 " + items.size() + " 项素材…");
        worker.execute(() -> {
            int saved = 0;
            for (StudioMedia.Item item : items) {
                boolean video = item.category() == StudioMedia.VIDEO;
                String ext = extension(item.file());
                String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, "咻咿素材-" + UUID.randomUUID() + "." + ext);
                values.put(MediaStore.MediaColumns.MIME_TYPE, mime == null ? video ? "video/mp4" : "image/" + ext : mime);
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, (video ? android.os.Environment.DIRECTORY_MOVIES
                        : android.os.Environment.DIRECTORY_PICTURES) + "/咻咿素材");
                values.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri destination = null;
                try {
                    destination = getContentResolver().insert(video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                            : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                    if (destination == null) throw new IOException("无法创建素材文件");
                    try (OutputStream stream = requireOutput(getContentResolver().openOutputStream(destination))) {
                        Files.copy(item.file().toPath(), stream);
                    }
                    values.clear();
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    if (getContentResolver().update(destination, values, null, null) != 1)
                        throw new IOException("无法完成相册保存");
                    saved++;
                } catch (Exception error) {
                    if (destination != null) try { getContentResolver().delete(destination, null, null); }
                    catch (RuntimeException ignored) {}
                }
            }
            int count = saved;
            runOnUiThread(() -> toast("已保存 " + count + " 项到相册" + (count == items.size() ? "" : " · 失败 " + (items.size() - count) + " 项")));
        });
    }

    private void moveLibraryItems(List<StudioMedia.Item> items, String group, Runnable refresh) {
        if (items.isEmpty()) return;
        worker.execute(() -> {
            String report;
            try {
                LinkedHashMap<File, JSONObject> updates = new LinkedHashMap<>();
                for (StudioMedia.Item item : items) {
                    File file = item.file(), folder = file.getParentFile();
                    if (!file.isFile()) continue;
                    JSONObject index = updates.get(folder);
                    if (index == null) { index = readLibraryIndex(folder); updates.put(folder, index); }
                    JSONObject entries = index.optJSONObject("items");
                    if (entries == null) { entries = new JSONObject(); index.put("items", entries); }
                    JSONObject details = entries.optJSONObject(file.getName());
                    if (details == null) { details = new JSONObject(); entries.put(file.getName(), details); }
                    details.put("group", group);
                }
                for (var entry : updates.entrySet()) writeLibraryIndex(entry.getKey(), entry.getValue());
                report = "已移到" + (group.isEmpty() ? "未分组" : "「" + group + "」");
            } catch (Exception error) { report = "部分素材未能移动，请重试"; }
            refreshLibraryAfterEdit(refresh, report);
        });
    }

    private void deleteLibraryItems(List<StudioMedia.Item> items, Runnable refresh) {
        deleteLibraryItems(items, refresh, false);
    }

    private void deleteLibraryItems(List<StudioMedia.Item> items, Runnable refresh, boolean fromPreview) {
        if (items.isEmpty()) return;
        Dialog dialog = new Dialog(this);
        LinearLayout panel = dialogContent(fromPreview ? "取消收藏这项素材？" : "删除 " + items.size() + " 项素材？");
        TextView message = label("将移除咻咿素材收藏中的副本。", 14, muted, false);
        panel.addView(message, spaced(-1, -2, 8));
        Button delete = button(fromPreview ? "取消收藏" : "删除", true, () -> {
            dialog.dismiss();
            worker.execute(() -> {
                    String report;
                    try {
                        existingLibraryHashes();
                        HashSet<String> selected = new HashSet<>();
                        for (StudioMedia.Item item : items) if (item.file().isFile()) selected.add(StudioMedia.fileHash(item.file()));
                        for (File folder : files(library)) {
                            if (!folder.isDirectory() || folder.getName().startsWith(".")) continue;
                            JSONObject index = readLibraryIndex(folder);
                            JSONObject entries = index.optJSONObject("items");
                            if (entries == null) continue;
                            boolean changed = false;
                            for (File file : files(folder)) {
                                JSONObject details = entries.optJSONObject(file.getName());
                                if (details == null || !selected.contains(details.optString("hash"))) continue;
                                Files.deleteIfExists(file.toPath());
                                entries.remove(file.getName());
                                changed = true;
                            }
                            if (changed) writeLibraryIndex(folder, index);
                        }
                        report = "已删除所选素材";
                    } catch (Exception error) { report = "部分素材未能删除，请重试"; }
                    refreshLibraryAfterEdit(refresh, report);
            });
        });
        styleButton(delete, Color.WHITE, dark ? 0xffdf5869 : 0xffd94855);
        panel.addView(pairedButtons(neutralButton(fromPreview ? "保留收藏" : "取消", dialog::dismiss), delete), spaced(-1, -2, 22));
        showPanel(dialog, panel, false);
    }

    private void refreshLibraryAfterEdit(Runnable refresh, String report) {
        runOnUiThread(() -> {
            if (isDestroyed()) return;
            readLibrary();
            refresh.run();
            toast(report);
        });
    }

    private void requestCover(ImageView view, StudioMedia.Item item, int size) {
        CoverKey key = new CoverKey(item.file(), size);
        if (key.equals(view.getTag())) return;
        view.setTag(key);
        Bitmap cached = covers.get(key);
        view.setImageBitmap(cached);
        if (cached != null) return;
        thumbnails.execute(() -> {
            if (!key.equals(view.getTag())) return;
            try {
                Bitmap image = item.category() == StudioMedia.VIDEO ? StudioMedia.videoFrame(item.file(), 0, Math.max(260, size))
                        : StudioMedia.squareCover(item.file(), size);
                covers.put(key, image);
                runOnUiThread(() -> { if (key.equals(view.getTag())) view.setImageBitmap(image); });
            } catch (Exception ignored) {
                runOnUiThread(() -> { if (key.equals(view.getTag())) view.setImageResource(R.drawable.studio_icon); });
            }
        });
    }

    private void pickZip() {
        if (importing) return;
        document(Intent.ACTION_OPEN_DOCUMENT, new String[]{"application/zip", "application/x-zip-compressed",
                "application/octet-stream"}, ZIP);
    }

    private void showLibraryImport(String current) {
        if (importing) return;
        Dialog dialog = new Dialog(this);
        LinearLayout panel = dialogContent("导入收藏素材");
        card(panel, "导入 ZIP", "导入备份收藏，自动合并重复素材", "folder", () -> { dialog.dismiss(); pickZip(); });
        card(panel, "从相册导入", "可多选图片、动图和视频", "image", () -> {
            dialog.dismiss();
            pickLibraryMedia(current, true);
        });
        card(panel, "从文件导入", "可多选本机素材", "phone", () -> {
            dialog.dismiss();
            pickLibraryMedia(current, false);
        });
        addDialogCancel(panel, dialog);
        showPanel(dialog, panel, true);
    }

    private void pickLibraryMedia(String current, boolean album) {
        libraryImportGroup = current == null ? "" : current;
        if (album && android.os.Build.VERSION.SDK_INT >= 33) {
            Intent picker = new Intent(MediaStore.ACTION_PICK_IMAGES);
            picker.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MediaStore.getPickImagesMaxLimit());
            try { startActivityForResult(picker, LIBRARY_PHONE); return; }
            catch (android.content.ActivityNotFoundException ignored) {}
        }
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        try { startActivityForResult(picker, LIBRARY_PHONE); }
        catch (android.content.ActivityNotFoundException error) { toast("此设备没有可用的文件选择器"); }
    }

    private List<String> libraryGroups() {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        try {
            JSONArray saved = new JSONArray(getPreferences(MODE_PRIVATE).getString("library_groups", "[]"));
            for (int i = 0; i < saved.length(); i++) names.add(saved.getString(i));
        } catch (org.json.JSONException ignored) {}
        for (ImportRecord record : records) {
            names.addAll(record.groups);
            for (StudioMedia.Item item : record.items) {
                String group = record.details(item).optString("group");
                if (!group.isEmpty()) names.add(group);
            }
        }
        return new ArrayList<>(names);
    }

    private void saveGroupOrder(List<String> groups) {
        getPreferences(MODE_PRIVATE).edit().putString("library_groups", new JSONArray(groups).toString()).apply();
    }

    private void showGroupManager(String[] activeGroup, Runnable returnToLibrary) {
        screen("管理分组", () -> { if (!updatingGroups) returnToLibrary.run(); }, null, null, -1, false);
        body.setPadding(dp(16), dp(6), dp(16), dp(16));
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        body.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        Button create = button("新建分组", true, () -> {
            if (!updatingGroups) editLibraryGroupName(libraryGroups(), null, name -> {
                List<String> names = libraryGroups();
                names.add(name);
                saveGroupOrder(names);
                activeGroup[0] = name;
                renderManagedGroups(list, scroll, activeGroup);
            }, null);
        });
        Drawable add = getDrawable(R.drawable.group_add).mutate();
        add.setTint(Color.WHITE);
        add.setBounds(0, 0, dp(19), dp(19));
        android.text.SpannableString caption = new android.text.SpannableString("  新建分组");
        caption.setSpan(new android.text.style.ImageSpan(add, android.text.style.ImageSpan.ALIGN_CENTER),
                0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        create.setText(caption);
        body.addView(create, spaced(-1, dp(48), 8));
        renderManagedGroups(list, scroll, activeGroup);
    }

    private void renderManagedGroups(LinearLayout list, ScrollView scroll, String[] activeGroup) {
        list.removeAllViews();
        ImportRecord library = libraryRecord(null);
        if (library.groups.isEmpty()) {
            TextView empty = label("还没有自定义分组", 13, muted, false);
            empty.setGravity(Gravity.CENTER);
            empty.setBackground(outline(surface, 14));
            list.addView(empty, new LinearLayout.LayoutParams(-1, dp(78)));
            return;
        }
        LinkedHashMap<String, List<File>> contents = new LinkedHashMap<>();
        for (String group : library.groups) contents.put(group, new ArrayList<>());
        for (StudioMedia.Item item : library.items) {
            List<File> group = contents.get(library.details(item).optString("group"));
            if (group != null) group.add(item.file());
        }
        Runnable refresh = () -> renderManagedGroups(list, scroll, activeGroup);
        GroupDrag drag = new GroupDrag(list, scroll, library.groups, refresh);
        for (var entry : contents.entrySet()) {
            String group = entry.getKey();
            List<File> items = entry.getValue();
            LinearLayout card = row();
            card.setPadding(dp(12), dp(10), dp(8), dp(10));
            card.setBackground(outline(surface, 14));
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
            cardParams.bottomMargin = dp(10);
            list.addView(card, cardParams);
            card.addView(iconBadge("folder", 50), new LinearLayout.LayoutParams(dp(50), dp(50)));
            LinearLayout text = new LinearLayout(this);
            text.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1);
            textParams.leftMargin = dp(12);
            card.addView(text, textParams);
            TextView title = label(group, 16, ink, true);
            title.setTypeface(componentFont(750));
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.addView(title);
            text.addView(label(items.size() + " 项", 12, muted, false));
            if (contents.size() > 1) {
                ImageView handle = icon(R.drawable.group_drag, accent);
                handle.setPadding(dp(12), dp(12), dp(12), dp(12));
                handle.setContentDescription("拖动排序 " + group);
                handle.setOnTouchListener((v, event) -> drag.touch(card, event));
                card.addView(handle, new LinearLayout.LayoutParams(dp(48), dp(48)));
            }
            TextView more = label("⋯", 22, ink, true);
            more.setGravity(Gravity.CENTER);
            more.setContentDescription(group + "的分组操作");
            more.setOnClickListener(v -> {
                if (!updatingGroups) showManagedGroupActions(v, group, items, activeGroup, refresh);
            });
            pressFeedback(more);
            card.addView(more, new LinearLayout.LayoutParams(dp(44), dp(48)));
        }
    }

    private void showManagedGroupActions(View anchor, String group, List<File> items,
                                         String[] activeGroup, Runnable refresh) {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setPadding(dp(5), dp(5), dp(5), dp(5));
        PopupWindow popup = new PopupWindow(menu, dp(154), -2, true);
        popup.setBackgroundDrawable(outline(surface, 16));
        popup.setElevation(dp(10));
        popup.setOutsideTouchable(true);
        addGroupAction(menu, "重命名", R.drawable.group_edit, ink, () -> {
            popup.dismiss();
            editLibraryGroupName(libraryGroups(), group, name -> {
                if (!group.equals(name)) updateLibraryGroup(group, name, activeGroup, refresh);
            }, null);
        });
        if (!items.isEmpty()) addGroupAction(menu, "导出收藏夹", R.drawable.extract_download, ink, () -> {
            popup.dismiss();
            export(items, true);
        });
        int danger = dark ? 0xfff09791 : 0xffad4741;
        addGroupAction(menu, "删除分组", R.drawable.dialog_trash, danger, () -> {
            popup.dismiss();
            Dialog dialog = new Dialog(this);
            LinearLayout panel = dialogContent("删除分组？");
            TextView summary = label(group + " · " + items.size() + " 项", 14, ink, true);
            summary.setBackground(shape(pale, 10));
            summary.setPadding(dp(12), dp(10), dp(12), dp(10));
            panel.addView(summary, spaced(-1, -2, 12));
            panel.addView(label("组内素材会移到「未分组」。", 14, muted, false), spaced(-1, -2, 12));
            Button delete = button("删除分组", true, () -> {
                dialog.dismiss();
                updateLibraryGroup(group, "", activeGroup, refresh);
            });
            styleButton(delete, Color.WHITE, dark ? 0xffdf5869 : 0xffd94855);
            panel.addView(pairedButtons(neutralButton("保留分组", dialog::dismiss), delete), spaced(-1, -2, 22));
            showPanel(dialog, panel, true);
        });
        popup.showAsDropDown(anchor, 0, dp(4), Gravity.END);
    }

    private void addGroupAction(LinearLayout menu, String name, int resource, int color, Runnable action) {
        TextView option = label(name, 14, color, true);
        option.setGravity(Gravity.CENTER_VERTICAL);
        option.setPadding(dp(12), 0, dp(12), 0);
        Drawable symbol = getDrawable(resource).mutate();
        symbol.setTint(color == ink ? accent : color);
        symbol.setBounds(0, 0, dp(19), dp(19));
        option.setCompoundDrawablesRelative(symbol, null, null, null);
        option.setCompoundDrawablePadding(dp(10));
        option.setOnClickListener(v -> action.run());
        pressFeedback(option);
        menu.addView(option, new LinearLayout.LayoutParams(-1, dp(46)));
    }

    private void updateLibraryGroup(String group, String replacement, String[] activeGroup, Runnable refresh) {
        if (updatingGroups) return;
        updatingGroups = true;
        worker.execute(() -> {
            boolean success = false;
            try {
                for (File folder : files(library)) {
                    if (!folder.isDirectory() || folder.getName().startsWith(".")) continue;
                    JSONObject index = readLibraryIndex(folder);
                    JSONArray names = index.optJSONArray("groups");
                    LinkedHashSet<String> updated = new LinkedHashSet<>();
                    boolean changed = false;
                    for (int i = 0; names != null && i < names.length(); i++) {
                        String name = names.optString(i);
                        if (name.equals(group)) {
                            changed = true;
                            if (!replacement.isEmpty()) updated.add(replacement);
                        } else updated.add(name);
                    }
                    JSONObject items = index.optJSONObject("items");
                    if (items != null) {
                        var keys = items.keys();
                        while (keys.hasNext()) {
                            JSONObject item = items.optJSONObject(keys.next());
                            if (item != null && group.equals(item.optString("group"))) {
                                item.put("group", replacement);
                                changed = true;
                            }
                        }
                    }
                    if (changed) {
                        if (!replacement.isEmpty()) updated.add(replacement);
                        index.put("groups", new JSONArray(updated));
                        writeLibraryIndex(folder, index);
                    }
                }
                success = true;
            } catch (IOException | org.json.JSONException ignored) { }
            boolean completed = success;
            runOnUiThread(() -> {
                updatingGroups = false;
                if (isDestroyed()) return;
                if (completed) {
                    List<String> groups = libraryGroups();
                    int position = groups.indexOf(group);
                    if (position >= 0) {
                        if (replacement.isEmpty()) groups.remove(position);
                        else groups.set(position, replacement);
                    }
                    saveGroupOrder(groups);
                    if (group.equals(activeGroup[0])) activeGroup[0] = replacement.isEmpty() ? null : replacement;
                }
                readLibrary();
                refresh.run();
                toast(!completed ? "分组未能完全更新，请重试" : replacement.isEmpty() ? "已删除分组" : "已重命名分组");
            });
        });
    }

    private final class GroupDrag {
        private final LinearLayout list;
        private final ScrollView scroll;
        private final List<String> order;
        private final Runnable refresh;
        private final Runnable autoScroll = this::scrollNearEdge;
        private final int[] scrollLocation = new int[2];
        private View moving;
        private int start, target, startScroll;
        private float startY, fingerY;

        GroupDrag(LinearLayout list, ScrollView scroll, List<String> order, Runnable refresh) {
            this.list = list;
            this.scroll = scroll;
            this.order = order;
            this.refresh = refresh;
        }

        boolean touch(View card, MotionEvent touch) {
            switch (touch.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    if (moving != null || updatingGroups) return false;
                    moving = card;
                    start = target = list.indexOfChild(card);
                    startY = fingerY = touch.getRawY();
                    startScroll = scroll.getScrollY();
                    scroll.requestDisallowInterceptTouchEvent(true);
                    card.setTranslationZ(dp(8));
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (moving != card) return false;
                    fingerY = touch.getRawY();
                    positionRows();
                    scroll.removeCallbacks(autoScroll);
                    scroll.postOnAnimation(autoScroll);
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moving != card) return false;
                    finish(touch.getActionMasked() == MotionEvent.ACTION_CANCEL);
                }
                default -> { return moving == card; }
            }
            return true;
        }

        private void positionRows() {
            int last = list.getChildCount() - 1;
            float top = moving.getTop() + fingerY - startY + scroll.getScrollY() - startScroll;
            top = Math.max(list.getChildAt(0).getTop(), Math.min(top, list.getChildAt(last).getTop()));
            moving.setTranslationY(top - moving.getTop());
            int next = start;
            while (next > 0 && top < list.getChildAt(next - 1).getTop() + moving.getHeight() / 2f) next--;
            while (next < last && top > list.getChildAt(next + 1).getTop() - moving.getHeight() / 2f) next++;
            if (next == target) return;
            target = next;
            int gap = moving.getHeight() + ((LinearLayout.LayoutParams) moving.getLayoutParams()).bottomMargin;
            for (int i = 0; i <= last; i++) if (i != start) {
                int offset = i >= target && i < start ? gap : i > start && i <= target ? -gap : 0;
                list.getChildAt(i).animate().translationY(offset).setDuration(150).start();
            }
        }

        private void scrollNearEdge() {
            if (moving == null || !list.isAttachedToWindow()) return;
            scroll.getLocationOnScreen(scrollLocation);
            int old = scroll.getScrollY();
            if (fingerY < scrollLocation[1] + dp(56)) scroll.scrollBy(0, -dp(9));
            else if (fingerY > scrollLocation[1] + scroll.getHeight() - dp(56)) scroll.scrollBy(0, dp(9));
            if (old != scroll.getScrollY()) {
                positionRows();
                scroll.postOnAnimation(autoScroll);
            }
        }

        private void finish(boolean cancelled) {
            scroll.removeCallbacks(autoScroll);
            scroll.requestDisallowInterceptTouchEvent(false);
            if (!cancelled && target != start) {
                order.add(target, order.remove(start));
                saveGroupOrder(order);
            }
            if (cancelled) for (int i = 0; i < list.getChildCount(); i++) {
                if (i != start) list.getChildAt(i).animate().translationY(0).setDuration(150).start();
            }
            int offset = cancelled ? 0 : list.getChildAt(target).getTop() - moving.getTop();
            moving.animate().translationY(offset).setDuration(150).withEndAction(() -> {
                moving = null;
                if (list.isAttachedToWindow()) refresh.run();
            }).start();
        }
    }

    private void chooseLibraryGroup(String title, List<String> groups, String current, String confirm,
                                    java.util.function.Consumer<String> accept) {
        Dialog dialog = new Dialog(this);
        LinearLayout panel = dialogContent(title);
        ScrollView scroll = new ScrollView(this);
        LinearLayout choices = new LinearLayout(this);
        choices.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(choices);
        panel.addView(scroll, spaced(-1, Math.min(dp(272), dp(56) * (groups.size() + 1)), 8));
        List<String> names = new ArrayList<>();
        names.add("");
        names.addAll(groups);
        String[] selected = {current == null ? "" : current};
        List<Button> options = new ArrayList<>();
        for (String group : names) {
            Button option = button(group.isEmpty() ? "未分组" : group, false, null);
            styleRecordFilter(option, group.equals(selected[0]));
            options.add(option);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(46));
            p.topMargin = dp(5);
            choices.addView(option, p);
            option.setOnClickListener(v -> {
                selected[0] = group;
                for (Button candidate : options) styleRecordFilter(candidate, candidate == option);
            });
        }
        panel.addView(button("新建分组", false, () -> {
            dialog.dismiss();
            editLibraryGroupName(groups, null, name -> {
                List<String> saved = libraryGroups();
                saved.add(name);
                saveGroupOrder(saved);
                List<String> updated = new ArrayList<>(groups);
                updated.add(name);
                chooseLibraryGroup(title, updated, name, confirm, accept);
            }, () -> chooseLibraryGroup(title, groups, selected[0], confirm, accept));
        }), new LinearLayout.LayoutParams(-1, dp(43)));
        panel.addView(pairedButtons(neutralButton("取消", dialog::dismiss),
                button(confirm, true, () -> { dialog.dismiss(); accept.accept(selected[0]); })),
                spaced(-1, -2, 10));
        showPanel(dialog, panel, true);
    }

    private void editLibraryGroupName(List<String> groups, String current, java.util.function.Consumer<String> accept,
                                      Runnable cancel) {
        Dialog dialog = new Dialog(this);
        LinearLayout panel = dialogContent(current == null ? "新建分组" : "重命名分组");
        panel.setFocusableInTouchMode(true);
        panel.addView(label("分组名称", 12, accent, true), spaced(-1, -2, 14));
        EditText name = new EditText(this);
        styleField(name, "例如：壁纸");
        name.setBackground(outline(surface, 10));
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(24)});
        name.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        name.setText(current);
        panel.addView(name, spaced(-1, dp(46), 5));
        TextView length = label("", 11, muted, false);
        length.setGravity(Gravity.END);
        panel.addView(length, spaced(-1, -2, 4));
        Button save = button(current == null ? "创建" : "保存", true, () -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty()) return;
            if (!value.equals(current) && (groups.contains(value) || value.equals("全部收藏") || value.equals("未分组"))) {
                name.setError("分组名称已存在");
                return;
            }
            dialog.dismiss();
            accept.accept(value);
        });
        Runnable update = () -> {
            length.setText(name.length() + " / 24");
            save.setEnabled(!name.getText().toString().trim().isEmpty());
        };
        name.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(android.text.Editable text) { update.run(); }
        });
        name.setOnEditorActionListener((view, action, event) ->
                action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE && save.isEnabled() && save.performClick());
        update.run();
        panel.addView(pairedButtons(neutralButton("取消", () -> {
            dialog.dismiss();
            if (cancel != null) cancel.run();
        }), save), spaced(-1, -2, 22));
        if (cancel != null) dialog.setOnCancelListener(v -> cancel.run());
        showPanel(dialog, panel, true);
    }

    private void pickPhone(Tool tool) {
        phoneTool = tool;
        document(Intent.ACTION_OPEN_DOCUMENT, new String[]{tool.category == 2 ? "video/*" : "image/*"}, PHONE);
    }

    private void document(String action, String[] types, int request) {
        Intent intent = new Intent(action).addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(types.length == 1 ? types[0] : "*/*");
        if (types.length > 1) intent.putExtra(Intent.EXTRA_MIME_TYPES, types);
        try { startActivityForResult(intent, request); }
        catch (android.content.ActivityNotFoundException error) { toast("此设备没有可用的文件选择器"); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PHONE) {
            Tool tool = phoneTool;
            phoneTool = null;
            if (result == RESULT_OK && data != null && data.getData() != null && tool != null) openPhone(data.getData(), tool);
        } else if (request == ZIP && result == RESULT_OK && data != null && data.getData() != null) {
            importZip(data.getData());
        } else if (request == LIBRARY_PHONE && result == RESULT_OK && data != null) {
            LinkedHashSet<Uri> files = new LinkedHashSet<>();
            android.content.ClipData clips = data.getClipData();
            if (clips != null) for (int i = 0; i < clips.getItemCount(); i++) {
                Uri item = clips.getItemAt(i).getUri();
                if (item != null) files.add(item);
            }
            if (data.getData() != null) files.add(data.getData());
            if (!files.isEmpty()) chooseLibraryGroup("导入 " + files.size() + " 项素材", libraryGroups(),
                    libraryImportGroup, "确认导入", group -> importLibraryPhone(files, group));
        } else if (request == EXPORT) {
            ExportRequest selected = exportRequest;
            exportRequest = null;
            if (result == RESULT_OK && data != null && data.getData() != null && selected != null)
                writeExport(data.getData(), selected);
        }
    }

    private void importZip(Uri uri) {
        if (importing) return;
        importing = true;
        String title = displayName(uri);
        showLibrary(null);
        worker.execute(() -> {
            String id = UUID.randomUUID().toString();
            File staging = new File(library, "." + id);
            int imported = 0;
            int duplicates = 0;
            String error = "";
            try {
                if (!staging.mkdirs()) throw new IOException("无法创建导入目录");
                HashSet<String> known = existingLibraryHashes();
                boolean backup = false;
                JSONObject metadata = new JSONObject();
                LinkedHashMap<String, String> staged = new LinkedHashMap<>();
                try (InputStream raw = getContentResolver().openInputStream(uri);
                     ZipInputStream zip = new ZipInputStream(new BufferedInputStream(requireStream(raw)))) {
                    long remaining = StudioMedia.MAX_ARCHIVE;
                    int entries = 0;
                    for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                        if (++entries > 20000) throw new IOException("ZIP 文件条目过多");
                        String entryName = entry.getName();
                        if (entryName.equals("xiuyi-records.version")) backup = true;
                        if (entryName.equals("favorite-metadata.json")) {
                            backup = true;
                            java.io.ByteArrayOutputStream json = new java.io.ByteArrayOutputStream();
                            remaining -= StudioMedia.copy(zip, json, Math.min(remaining, 4L * 1024 * 1024));
                            metadata = new JSONObject(json.toString(java.nio.charset.StandardCharsets.UTF_8.name()));
                            continue;
                        }
                        if (entry.isDirectory() || !StudioMedia.mediaName(entryName)
                                || backup && !isBackupFavorite(entryName)) {
                            remaining -= StudioMedia.copy(zip, null, remaining);
                            continue;
                        }
                        File temp = new File(staging, ".media");
                        try (OutputStream out = Files.newOutputStream(temp.toPath())) {
                            remaining -= StudioMedia.copy(zip, out, Math.min(remaining, StudioMedia.MAX_ITEM));
                        }
                        String type = readType(temp);
                        if (type == null) { temp.delete(); continue; }
                        String name = String.format(Locale.ROOT, "%05d.%s", staged.size() + 1, type);
                        Files.move(temp.toPath(), new File(staging, name).toPath());
                        staged.put(name, entryName);
                    }
                }
                JSONObject entries = new JSONObject();
                JSONArray folderNames = metadata.optJSONArray("groups");
                JSONObject assignments = metadata.optJSONObject("assignments");
                JSONObject sources = metadata.optJSONObject("sources");
                java.util.LinkedHashSet<String> groups = new java.util.LinkedHashSet<>();
                for (int i = 0; folderNames != null && i < folderNames.length(); i++) {
                    String name = folderNames.optString(i);
                    if (!name.isEmpty()) groups.add(name);
                }
                for (var entry : staged.entrySet()) {
                    String name = entry.getValue();
                    if (backup && !isBackupFavorite(name)) {
                        Files.delete(new File(staging, entry.getKey()).toPath());
                        continue;
                    }
                    String leaf = name.substring(name.lastIndexOf('/') + 1);
                    String hash = leaf.substring(0, leaf.lastIndexOf('.'));
                    File file = new File(staging, entry.getKey());
                    String digest = StudioMedia.fileHash(file);
                    if (!known.add(digest)) {
                        Files.delete(file.toPath());
                        duplicates++;
                        continue;
                    }
                    String group = assignments == null ? "" : assignments.optString(hash);
                    if (!group.isEmpty()) groups.add(group);
                    JSONObject source = sources == null ? null : sources.optJSONObject(hash);
                    String searchTitle = backup ? source == null ? "" : source.optString("caption") : leaf;
                    entries.put(entry.getKey(), new JSONObject().put("group", group)
                            .put("search", searchTitle.toLowerCase(Locale.ROOT)).put("hash", digest));
                    imported++;
                }
                if (imported == 0 && duplicates == 0)
                    throw new IOException(backup ? "备份中没有可导入的收藏素材" : "ZIP 中没有可读取的素材");
                if (imported > 0) publishImport(staging, id, title, new JSONArray(groups), entries);
                else staging.delete();
            } catch (Exception failure) {
                error = failure.getMessage() == null ? "无法读取 ZIP" : failure.getMessage();
                for (File file : files(staging)) file.delete();
                staging.delete();
            }
            finishLibraryImport(imported, duplicates, 0, error, null);
        });
    }

    private void importLibraryPhone(LinkedHashSet<Uri> selected, String group) {
        if (importing) return;
        importing = true;
        showLibrary(null);
        worker.execute(() -> {
            String id = UUID.randomUUID().toString();
            File staging = new File(library, "." + id);
            JSONObject items = new JSONObject();
            int added = 0, duplicate = 0, failed = 0;
            String error = "";
            try {
                if (!staging.mkdirs()) throw new IOException("无法创建导入目录");
                HashSet<String> known = existingLibraryHashes();
                for (Uri uri : selected) {
                    File temp = new File(staging, ".media");
                    try {
                        try (InputStream input = getContentResolver().openInputStream(uri);
                             OutputStream out = Files.newOutputStream(temp.toPath())) {
                            StudioMedia.copy(requireStream(input), out, StudioMedia.MAX_ITEM);
                        }
                        String type = readType(temp);
                        if (type == null) { failed++; continue; }
                        String hash = StudioMedia.fileHash(temp);
                        if (!known.add(hash)) { duplicate++; continue; }
                        String name = String.format(Locale.ROOT, "%05d.%s", added + 1, type);
                        Files.move(temp.toPath(), new File(staging, name).toPath());
                        items.put(name, new JSONObject().put("group", group).put("hash", hash)
                                .put("search", displayName(uri).toLowerCase(Locale.ROOT)));
                        added++;
                    } catch (Exception failure) { failed++; }
                    finally { temp.delete(); }
                }
                if (added > 0) publishImport(staging, id, "手机导入",
                        group.isEmpty() ? new JSONArray() : new JSONArray(Collections.singletonList(group)), items);
                else staging.delete();
            } catch (Exception failure) {
                error = failure.getMessage() == null ? "无法导入手机素材" : failure.getMessage();
                for (File file : files(staging)) file.delete();
                staging.delete();
            }
            finishLibraryImport(added, duplicate, failed, error, group);
        });
    }

    private void finishLibraryImport(int added, int duplicate, int failed, String error, String group) {
        runOnUiThread(() -> {
            if (isDestroyed()) return;
            importing = false;
            readLibrary();
            showLibrary(null, 0, group, "");
            Dialog dialog = new Dialog(this);
            LinearLayout panel = dialogContent(error.isEmpty() ? "导入完成" : "导入失败");
            String detail = error.isEmpty() ? "新增 " + added + " 项 · 合并重复 " + duplicate + " 项" : error;
            if (error.isEmpty() && failed > 0) detail += " · 失败 " + failed + " 项";
            TextView message = label(detail, 14, muted, false);
            message.setPadding(0, dp(12), 0, dp(14));
            panel.addView(message);
            panel.addView(button("完成", true, dialog::dismiss), new LinearLayout.LayoutParams(-1, dp(44)));
            showPanel(dialog, panel, false);
        });
    }

    private void publishImport(File staging, String id, String title, JSONArray groups, JSONObject items) throws Exception {
        writeLibraryIndex(staging, new JSONObject().put("groups", groups).put("items", items));
        Files.write(new File(staging, "name.txt").toPath(), title.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.move(staging.toPath(), new File(library, id).toPath());
    }

    private HashSet<String> existingLibraryHashes() throws Exception {
        HashSet<String> hashes = new HashSet<>();
        for (File folder : files(library)) {
            if (!folder.isDirectory() || folder.getName().startsWith(".")) continue;
            JSONObject index = readLibraryIndex(folder);
            JSONObject items = index.optJSONObject("items");
            if (items == null) { items = new JSONObject(); index.put("items", items); }
            boolean changed = false;
            for (File file : files(folder)) {
                if (!file.isFile() || !StudioMedia.mediaName(file.getName())) continue;
                JSONObject item = items.optJSONObject(file.getName());
                if (item == null) { item = new JSONObject(); items.put(file.getName(), item); }
                String hash = item.optString("hash");
                if (hash.isEmpty()) {
                    hash = StudioMedia.fileHash(file);
                    item.put("hash", hash);
                    changed = true;
                }
                hashes.add(hash);
            }
            if (changed) writeLibraryIndex(folder, index);
        }
        return hashes;
    }

    private static JSONObject readLibraryIndex(File folder) throws IOException, org.json.JSONException {
        File index = new File(folder, "index.json");
        return index.isFile() ? new JSONObject(new String(Files.readAllBytes(index.toPath()), java.nio.charset.StandardCharsets.UTF_8))
                : new JSONObject();
    }

    private static void writeLibraryIndex(File folder, JSONObject index) throws IOException {
        File temp = new File(folder, ".index.tmp");
        try {
            Files.write(temp.toPath(), index.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Files.move(temp.toPath(), new File(folder, "index.json").toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally { temp.delete(); }
    }

    private static boolean isBackupFavorite(String name) {
        return name.startsWith("favorites/") && name.indexOf('/', "favorites/".length()) == -1
                && !name.contains("\\");
    }

    private void openPhone(Uri uri, Tool tool) {
        LinearLayout token = page;
        Dialog progress = new Dialog(this);
        progress.setCanceledOnTouchOutside(false);
        boolean[] cancelled = {false};
        progress.setOnCancelListener(ignored -> cancelled[0] = true);
        Runnable showProgress = () -> {
            if (isFinishing() || isDestroyed() || token != page) return;
            LinearLayout panel = dialogContent("正在读取手机素材…");
            ProgressBar indicator = new ProgressBar(this);
            indicator.setIndeterminateTintList(ColorStateList.valueOf(accent));
            panel.addView(indicator, spaced(-1, dp(32), 14));
            showPanel(progress, panel, false);
        };
        token.postDelayed(showProgress, 200);
        worker.execute(() -> {
            File directory = new File(getCacheDir(), "phone");
            File pending = new File(directory, UUID.randomUUID().toString());
            try {
                if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建临时目录");
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = Files.newOutputStream(pending.toPath())) {
                    StudioMedia.copy(requireStream(in), out, StudioMedia.MAX_ITEM);
                }
                String type = readType(pending);
                StudioMedia.Item item = type == null ? null : new StudioMedia.Item(pending, type);
                if (item == null || item.category() != tool.category)
                    throw new IOException("请选择" + TYPES[tool.category] + "文件");
                runOnUiThread(() -> {
                    token.removeCallbacks(showProgress);
                    if (progress.isShowing()) progress.dismiss();
                    if (!cancelled[0] && !isFinishing() && !isDestroyed() && token == page)
                        edit(tool, item, this::showHome);
                    else pending.delete();
                });
            } catch (Exception error) {
                pending.delete();
                runOnUiThread(() -> {
                    token.removeCallbacks(showProgress);
                    if (progress.isShowing()) progress.dismiss();
                    if (!cancelled[0] && token == page) toast(error.getMessage() == null ? "无法读取手机素材" : error.getMessage());
                });
            }
        });
    }

    private static InputStream requireStream(InputStream in) throws IOException {
        if (in == null) throw new IOException("无法打开所选文件");
        return in;
    }

    private static String readType(File file) throws IOException {
        try (InputStream in = Files.newInputStream(file.toPath())) {
            byte[] bytes = new byte[32];
            int count = 0;
            while (count < bytes.length) {
                int read = in.read(bytes, count, bytes.length - count);
                if (read < 0) break;
                count += read;
            }
            return StudioMedia.type(Arrays.copyOf(bytes, count));
        }
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && !name.trim().isEmpty()) return name;
            }
        } catch (Exception ignored) { }
        return "导入素材.zip";
    }

    private static File[] files(File directory) {
        File[] files = directory.listFiles();
        return files == null ? new File[0] : files;
    }

    private void showPreview(List<StudioMedia.Item> items, int index, Runnable returnToGrid, boolean editable) {
        Dialog dialog = new Dialog(this);
        previewDialog = dialog;
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        dialog.setOnDismissListener(ignored -> {
            if (previewDialog == dialog) {
                previewDialog = null;
                stopPreview();
            }
        });
        renderPreview(dialog, scroll, items, index, returnToGrid, editable);
        showCard(dialog, scroll, 360);
    }

    private void renderPreview(Dialog dialog, ScrollView scroll, List<StudioMedia.Item> items,
                               int index, Runnable refresh, boolean editable) {
        stopPreview();
        StudioMedia.Item item = items.get(index);
        List<StudioMedia.Item> single = Collections.singletonList(item);
        boolean isVideo = item.category() == StudioMedia.VIDEO;
        LinearLayout panel = dialogContent("素材预览");
        panel.setPadding(dp(16), dp(16), dp(16), dp(16));
        String format = item.type().toUpperCase(Locale.ROOT);
        String bytes = android.text.format.Formatter.formatShortFileSize(this, item.file().length());
        TextView info = label(format + " · " + bytes, 11, muted, false);
        panel.addView(info);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(shape(isVideo ? Color.BLACK : track, 15));
        frame.setClipToOutline(true);
        int height = Math.min(dp(264), Math.round(getResources().getDisplayMetrics().heightPixels * 0.30f));
        panel.addView(frame, spaced(-1, height, 16));
        VideoView video = isVideo ? previewVideo(frame, item) : null;
        if (video == null) {
            ImageView image = imageView();
            image.setBackgroundColor(Color.TRANSPARENT);
            frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
            loadDrawable(item, image, (width, heightPx) ->
                    info.setText(format + " · " + width + " × " + heightPx + " · " + bytes));
            frame.setOnClickListener(v -> fullscreenPreview(item, null, false));
            frame.setContentDescription("放大图片");
        } else {
            addVideoPlayback(video, panel, (width, heightPx) ->
                    info.setText(format + " · " + width + " × " + heightPx + " · " + bytes));
        }
        ImageView expand = icon(R.drawable.preview_expand, Color.WHITE);
        expand.setPadding(dp(8), dp(8), dp(8), dp(8));
        expand.setBackground(shape(0xb31b2537, 10));
        expand.setContentDescription(isVideo ? "放大视频" : "放大图片");
        expand.setOnClickListener(v -> fullscreenPreview(item, video, editable));
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP | Gravity.END);
        corner.setMargins(dp(8), dp(8), dp(8), dp(8));
        frame.addView(expand, corner);

        if (items.size() > 1) {
            LinearLayout navigation = row();
            for (int direction : new int[]{-1, 1}) {
                if (direction == 1) {
                    TextView pageNumber = label((index + 1) + " / " + items.size(), 12, muted, true);
                    pageNumber.setGravity(Gravity.CENTER);
                    navigation.addView(pageNumber, new LinearLayout.LayoutParams(0, -1, 1));
                }
                ImageView arrow = iconButton(R.drawable.extract_chevron, direction < 0 ? "上一项素材" : "下一项素材",
                        () -> renderPreview(dialog, scroll, items, index + direction, refresh, editable));
                arrow.setColorFilter(accent);
                arrow.setRotation(direction * -90);
                arrow.setBackground(shape(pale, 12));
                arrow.setEnabled(index + direction >= 0 && index + direction < items.size());
                arrow.setAlpha(arrow.isEnabled() ? 1f : 0.35f);
                navigation.addView(arrow, new LinearLayout.LayoutParams(dp(44), -1));
            }
            panel.addView(navigation, spaced(-1, dp(44), 8));
        }
        if (!editable) {
            String group = records.stream().filter(record -> record.folder.equals(item.file().getParentFile()))
                    .findFirst().map(record -> record.details(item).optString("group")).orElse("");
            LinearLayout move = row();
            move.setPadding(dp(10), 0, dp(8), 0);
            move.setBackground(shape(track, 10));
            move.addView(icon(R.drawable.library_folder, accent), new LinearLayout.LayoutParams(dp(18), dp(18)));
            LinearLayout.LayoutParams title = new LinearLayout.LayoutParams(0, -2, 1);
            title.leftMargin = dp(8);
            move.addView(label("移到分组", 13, ink, true), title);
            TextView name = label(group.isEmpty() ? "未分组" : group, 11, muted, false);
            name.setMaxWidth(dp(90));
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            move.addView(name);
            move.addView(icon(R.drawable.home_chevron, muted), new LinearLayout.LayoutParams(dp(15), dp(15)));
            move.setOnClickListener(v -> {
                dialog.dismiss();
                chooseLibraryGroup("移到分组", libraryGroups(), group, "确认移动",
                        chosen -> moveLibraryItems(single, chosen, refresh));
            });
            pressFeedback(move);
            panel.addView(move, spaced(-1, dp(44), 8));
        }
        View divider = new View(this);
        divider.setBackgroundColor(line);
        panel.addView(divider, spaced(-1, dp(1), 14));
        LinearLayout actions = row();
        if (!editable) previewAction(actions, "取消收藏", R.drawable.dialog_heart_filled, false,
                () -> deleteLibraryItems(single, () -> { dialog.dismiss(); refresh.run(); }, true), accent);
        previewAction(actions, "分享", R.drawable.dialog_share, false, () -> shareLibraryItems(single), ink);
        if (editable && video != null) previewAction(actions, "截帧", R.drawable.dialog_camera, false,
                () -> capturePreviewFrame(item, video, dialog), ink);
        previewAction(actions, "关闭", R.drawable.dialog_close, false, dialog::dismiss, ink);
        previewAction(actions, "保存", R.drawable.extract_download, true, () -> {
            dialog.dismiss();
            saveLibraryItems(single);
        }, Color.WHITE);
        panel.addView(actions, spaced(-1, -2, 12));
        if (editable) {
            LinearLayout tools = row();
            for (Tool tool : Tool.values()) if (tool.category == item.category()) {
                Button action = button(tool.name, false, () -> {
                    dialog.dismiss();
                    edit(tool, item, () -> { refresh.run(); showPreview(items, index, refresh, true); });
                });
                addPreviewButton(tools, action, 44);
            }
            panel.addView(tools, spaced(-1, -2, 8));
        }
        scroll.removeAllViews();
        scroll.addView(panel, new ScrollView.LayoutParams(-1, -2));
        scroll.scrollTo(0, 0);
        if (video != null) video.start();
    }

    private void previewAction(LinearLayout actions, String title, int resource, boolean primary, Runnable action, int color) {
        Button button = primary ? button(title, true, action) : neutralButton(title, action);
        button.setTextColor(color);
        button.setSingleLine(true);
        button.setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        button.setPadding(dp(2), dp(8), dp(2), dp(8));
        Drawable symbol = getDrawable(resource).mutate();
        symbol.setTint(color);
        symbol.setBounds(0, 0, dp(18), dp(18));
        button.setCompoundDrawablesRelative(null, symbol, null, null);
        button.setCompoundDrawablePadding(dp(5));
        addPreviewButton(actions, button, 58);
    }

    private void addPreviewButton(LinearLayout row, Button button, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(height), 1);
        if (row.getChildCount() > 0) params.leftMargin = dp(8);
        row.addView(button, params);
    }

    private void showCard(Dialog dialog, View content, int maxWidth) {
        content.setBackground(outline(surface, 24));
        dialog.setContentView(content);
        android.view.Window window = dialog.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setDimAmount(dark ? 0.55f : 0.42f);
        dialog.show();
        window.setLayout(Math.min(dp(maxWidth), getResources().getDisplayMetrics().widthPixels - dp(32)), -2);
    }

    private void stopPreview() {
        if (playing != null) playing.stopPlayback();
        if (animated != null) animated.stop();
        playing = null;
        animated = null;
    }

    private VideoView previewVideo(FrameLayout frame, StudioMedia.Item item) {
        VideoView video = new VideoView(this);
        frame.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        video.setOnErrorListener((view, what, extra) -> { toast("当前设备无法播放此视频"); return true; });
        video.setVideoPath(item.file().getAbsolutePath());
        playing = video;
        return video;
    }

    private void fullscreenPreview(StudioMedia.Item item, VideoView inline, boolean allowCapture) {
        Dialog fullscreen = new Dialog(this, android.R.style.Theme_Material_NoActionBar);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.BLACK);
        android.view.Window window = fullscreen.getWindow();
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            layout.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets safe = insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
        }
        LinearLayout bar = row();
        bar.setPadding(dp(16), 0, dp(8), 0);
        bar.addView(label(inline == null ? "图片预览" : "视频预览", 16, Color.WHITE, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        ImageView close = iconButton(R.drawable.dialog_close, "退出全屏", fullscreen::dismiss);
        close.setColorFilter(Color.WHITE);
        bar.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
        layout.addView(bar, new LinearLayout.LayoutParams(-1, dp(52)));
        FrameLayout frame = new FrameLayout(this);
        layout.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));
        if (inline != null) {
            boolean resume = inline.isPlaying();
            inline.pause();
            VideoView video = previewVideo(frame, item);
            video.setContentDescription("全屏视频");
            android.widget.MediaController controller = new android.widget.MediaController(this);
            video.setMediaController(controller);
            LinearLayout speeds = row();
            speeds.setPadding(dp(10), 0, dp(10), 0);
            layout.addView(speeds, 1, new LinearLayout.LayoutParams(-1, dp(44)));
            video.setOnPreparedListener(player -> {
                for (float speed : new float[]{0.5f, 1f, 1.5f, 2f}) {
                    String name = (speed == (int) speed ? Integer.toString((int) speed) : Float.toString(speed)) + "×";
                    Button option = button(name, false, null);
                    option.setContentDescription("播放倍速 " + name);
                    styleButton(option, Color.WHITE, speed == 1f ? 0xff3458e8 : 0xff252525);
                    option.setOnClickListener(v -> {
                        boolean running = video.isPlaying();
                        try {
                            player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));
                        } catch (IllegalArgumentException | IllegalStateException error) {
                            toast("当前视频无法切换到这个倍速");
                            return;
                        }
                        if (!running) video.pause();
                        for (int i = 0; i < speeds.getChildCount(); i++) {
                            Button choice = (Button) speeds.getChildAt(i);
                            styleButton(choice, Color.WHITE, choice == option ? 0xff3458e8 : 0xff252525);
                        }
                    });
                    addPreviewButton(speeds, option, 38);
                }
            });
            if (allowCapture) {
                TextView capture = label("截帧", 14, Color.WHITE, true);
                capture.setGravity(Gravity.CENTER);
                capture.setOnClickListener(v -> capturePreviewFrame(item, video, fullscreen));
                bar.addView(capture, 1, new LinearLayout.LayoutParams(dp(64), -1));
            }
            video.seekTo(inline.getCurrentPosition());
            video.start();
            fullscreen.setOnDismissListener(ignored -> {
                controller.hide();
                int position = video.getCurrentPosition();
                video.stopPlayback();
                if (playing == video) {
                    playing = inline;
                    if (position > 0) inline.seekTo(position);
                    if (resume) inline.start();
                }
            });
        } else {
            Animatable original = animated;
            if (original != null) original.stop();
            ImageView image = imageView();
            image.setBackgroundColor(Color.BLACK);
            image.setContentDescription("全屏图片");
            frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
            android.view.ScaleGestureDetector zoom = new android.view.ScaleGestureDetector(this,
                    new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override public boolean onScale(android.view.ScaleGestureDetector detector) {
                            float scale = Math.max(1f, Math.min(4f, image.getScaleX() * detector.getScaleFactor()));
                            image.setScaleX(scale);
                            image.setScaleY(scale);
                            return true;
                        }
                    });
            image.setOnTouchListener((view, event) -> { zoom.onTouchEvent(event); return true; });
            loadDrawable(item, image, null);
            fullscreen.setOnDismissListener(ignored -> {
                if (animated != null) animated.stop();
                animated = original;
                if (original != null) original.start();
            });
        }
        fullscreen.setContentView(layout);
        fullscreen.show();
        window.setLayout(-1, -1);
        layout.requestApplyInsets();
    }

    private void capturePreviewFrame(StudioMedia.Item item, VideoView video, Dialog owner) {
        if (video.getDuration() <= 0) { toast("视频还在加载"); return; }
        video.pause();
        int position = Math.min(video.getDuration() - 1, video.getCurrentPosition());
        worker.execute(() -> {
            try {
                Bitmap bitmap = StudioMedia.videoFrame(item.file(), position * 1000L, 1080);
                runOnUiThread(() -> {
                    if (!owner.isShowing() || !video.isAttachedToWindow() || isDestroyed()) { bitmap.recycle(); return; }
                    Dialog capture = new Dialog(this);
                    LinearLayout panel = dialogContent("视频截帧");
                    panel.addView(label(time(position) + " · PNG", 12, muted, false));
                    ImageView image = imageView();
                    image.setImageBitmap(bitmap);
                    panel.addView(image, spaced(-1, dp(224), 12));
                    panel.addView(pairedButtons(neutralButton("关闭", capture::dismiss), button("生成 PNG", true, () -> {
                        capture.dismiss();
                        owner.dismiss();
                        if (previewDialog != null && owner != previewDialog) previewDialog.dismiss();
                        enqueue("视频截帧", "png", out -> {
                            Bitmap full = StudioMedia.videoFrame(item.file(), position * 1000L, 0);
                            try { StudioMedia.png(full, out); } finally { full.recycle(); }
                        });
                    })), spaced(-1, -2, 12));
                    showPanel(capture, panel, false);
                });
            } catch (Exception error) { runOnUiThread(() -> toast("未能截取画面")); }
        });
    }
    private ImageView imageView() {
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackground(outline(surface, 16));
        image.setClipToOutline(true);
        return image;
    }

    private void loadDrawable(StudioMedia.Item item, ImageView view, java.util.function.BiConsumer<Integer, Integer> dimensions) {
        worker.execute(() -> {
            try {
                int[] size = new int[2];
                Drawable drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(item.file()), (decoder, info, source) -> {
                    int width = info.getSize().getWidth(), height = info.getSize().getHeight();
                    size[0] = width;
                    size[1] = height;
                    double scale = Math.min(1, 1920.0 / Math.max(width, height));
                    decoder.setTargetSize(Math.max(1, (int) (width * scale)), Math.max(1, (int) (height * scale)));
                });
                runOnUiThread(() -> {
                    if (!view.isAttachedToWindow() || isDestroyed()) return;
                    view.setImageDrawable(drawable);
                    if (dimensions != null) dimensions.accept(size[0], size[1]);
                    if (drawable instanceof Animatable animation) { animated = animation; animation.start(); }
                });
            } catch (Exception error) { runOnUiThread(() -> toast("无法预览这项素材")); }
        });
    }

    private VideoView video(StudioMedia.Item item) {
        FrameLayout player = new FrameLayout(this);
        player.setBackground(shape(Color.BLACK, 16));
        player.setClipToOutline(true);
        body.addView(player, new LinearLayout.LayoutParams(-1, 0, 1));
        VideoView video = previewVideo(player, item);
        video.start();
        return video;
    }

    private void addVideoPlayback(VideoView video, LinearLayout panel, java.util.function.BiConsumer<Integer, Integer> dimensions) {
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        panel.addView(controls);
        SeekBar position = timeline();
        position.setContentDescription("播放进度");
        position.setEnabled(false);
        controls.addView(position);
        LinearLayout status = row();
        TextView elapsed = label(time(0), 12, muted, false);
        Button playback = neutralButton("暂停", () -> {
            if (video.isPlaying()) video.pause();
            else video.start();
        });
        playback.setEnabled(false);
        status.addView(elapsed, new LinearLayout.LayoutParams(0, -2, 1));
        status.addView(playback, new LinearLayout.LayoutParams(dp(68), dp(44)));
        controls.addView(status);
        video.setOnPreparedListener(media -> {
            dimensions.accept(media.getVideoWidth(), media.getVideoHeight());
            int duration = Math.max(0, video.getDuration());
            position.setMax(duration);
            position.setEnabled(duration > 0);
            playback.setEnabled(duration > 0);
            seek(position, (value, fromUser) -> { if (fromUser) video.seekTo(value); });
            position.post(new Runnable() {
                @Override public void run() {
                    if (!position.isAttachedToWindow()) return;
                    int current = video.getCurrentPosition();
                    position.setProgress(current);
                    elapsed.setText(time(current) + " / " + time(duration));
                    playback.setText(video.isPlaying() ? "暂停" : "播放");
                    position.postDelayed(this, 250);
                }
            });
        });
    }

    private void edit(Tool tool, StudioMedia.Item item, Runnable returnTo) {
        screen(tool.name, returnTo, null, null, -1, false);
        if (tool.category == StudioMedia.VIDEO) editVideo(tool, item);
        else if (tool.category == StudioMedia.ANIMATED) editAnimation(tool, item);
        else editImage(tool, item);
    }

    private void editImage(Tool tool, StudioMedia.Item item) {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(outline(surface, 16));
        frame.setClipToOutline(true);
        body.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));
        CropView crop = new CropView(tool == Tool.CROP);
        frame.addView(crop, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout controls = editorControls();
        Button save;
        ResizeControls resize;
        if (tool == Tool.CROP) {
            resize = null;
            controls.addView(label("拖动框内移动，拖动四角调整大小", 13, muted, false));
            Button ratio = neutralButton("比例 · 自由", null);
            ratio.setOnClickListener(v -> chooseCropRatio(crop, ratio));
            save = button("生成", true, () -> {
                RectF box = new RectF(crop.selection);
                CropRatio ratioSelection = crop.ratio;
                chooseImageFormat(format -> saveImageToGallery(item, "裁剪", format, original -> {
                    android.graphics.Rect pixels = cropPixels(box, ratioSelection, original.getWidth(), original.getHeight());
                    return Bitmap.createBitmap(original, pixels.left, pixels.top, pixels.width(), pixels.height());
                }));
            });
            controls.addView(pairedButtons(ratio, save), spaced(-1, -2, 10));
        } else {
            resize = new ResizeControls(controls);
            save = button("生成", true, () -> {
                int targetWidth = resize.targetWidth, targetHeight = resize.targetHeight;
                chooseImageFormat(format -> saveImageToGallery(item, "调整尺寸", format,
                        original -> Bitmap.createScaledBitmap(original, targetWidth, targetHeight, true)));
            });
            resize.generate = save;
            controls.addView(pairedButtons(resize.choose, save), spaced(-1, -2, 10));
        }
        save.setEnabled(false);
        worker.execute(() -> {
            try {
                int[] source = resize == null ? null : new int[2];
                Bitmap preview = StudioMedia.bitmap(item.file(), 1320, source);
                runOnUiThread(() -> {
                    if (!crop.isAttachedToWindow()) { preview.recycle(); return; }
                    crop.bitmap = preview;
                    crop.setRatio(crop.ratio);
                    if (resize == null) save.setEnabled(true);
                    else resize.setSource(source[0], source[1]);
                });
            } catch (Exception error) { runOnUiThread(() -> toast("无法打开图片")); }
        });
    }

    private final class ResizeControls {
        final TextView source = label("正在读取原图尺寸…", 13, muted, true);
        final Button choose = neutralButton("选择尺寸", this::showSizes);
        int sourceWidth, sourceHeight, targetWidth, targetHeight, selectedPercent;
        Button generate;

        ResizeControls(LinearLayout controls) {
            controls.addView(source);
            choose.setEnabled(false);
            choose.setSingleLine(true);
            choose.setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        }

        void setSource(int width, int height) {
            sourceWidth = width;
            sourceHeight = height;
            source.setText("原图尺寸  " + dimensions(width, height) + " px");
            choose.setEnabled(true);
            selectSize(width, height, 100);
        }

        private void selectSize(int width, int height, int percent) {
            targetWidth = width;
            targetHeight = height;
            selectedPercent = percent;
            choose.setText("尺寸 · " + dimensions(width, height));
            generate.setEnabled(validSize(width, height));
        }

        private String dimensions(int width, int height) {
            return width + " × " + height;
        }

        private boolean validSize(int width, int height) {
            return width > 0 && height > 0 && width <= MAX_IMAGE_DIMENSION && height <= MAX_IMAGE_DIMENSION;
        }

        private void showSizes() {
            Dialog dialog = new Dialog(StudioActivity.this);
            LinearLayout sheet = dialogContent("选择尺寸");
            LinearLayout options = null;
            for (int percent : new int[]{25, 50, 75, 100}) {
                int width = Math.max(1, (int) Math.round(sourceWidth * (percent / 100.0)));
                int height = Math.max(1, (int) Math.round(sourceHeight * (percent / 100.0)));
                if (percent == 25 || percent == 75) {
                    options = row();
                    options.setBaselineAligned(false);
                    sheet.addView(options, spaced(-1, dp(56), 8));
                }
                String caption = percent + "%\n" + dimensions(width, height);
                Button option = button(caption, selectedPercent == percent, () -> {
                    selectSize(width, height, percent);
                    dialog.dismiss();
                });
                if (selectedPercent != percent) styleButton(option, ink, track);
                option.setContentDescription(percent + "% · " + dimensions(width, height));
                option.setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
                option.setEnabled(validSize(width, height));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
                if (options.getChildCount() > 0) params.leftMargin = dp(8);
                options.addView(option, params);
            }
            Button custom = neutralButton("自定义", () -> { dialog.dismiss(); showCustomSize(); });
            if (selectedPercent == 0) styleButton(custom, Color.WHITE, accent);
            sheet.addView(custom, spaced(-1, dp(44), 8));
            addDialogCancel(sheet, dialog);
            showPanel(dialog, sheet, true);
        }

        private void showCustomSize() {
            Dialog dialog = new Dialog(StudioActivity.this);
            LinearLayout panel = dialogContent("自定义尺寸");
            panel.setFocusableInTouchMode(true);
            EditText width = dimensionField("宽度", targetWidth);
            EditText height = dimensionField("高度", targetHeight);
            LinearLayout fields = row();
            fields.addView(width, new LinearLayout.LayoutParams(0, dp(44), 1));
            TextView times = label("×", 16, muted, false);
            times.setGravity(Gravity.CENTER);
            fields.addView(times, new LinearLayout.LayoutParams(dp(28), -2));
            fields.addView(height, new LinearLayout.LayoutParams(0, dp(44), 1));
            panel.addView(fields, spaced(-1, -2, 12));
            TextView range = label("宽、高各 1–" + MAX_IMAGE_DIMENSION + " px", 12, muted, false);
            panel.addView(range, spaced(-1, -2, 8));
            Button confirm = button("确定", true, () -> {
                selectSize(fieldValue(width), fieldValue(height), 0);
                dialog.dismiss();
            });
            boolean[] syncing = {false};
            watchDimension(width, height, sourceHeight / (double) sourceWidth, confirm, range, syncing);
            watchDimension(height, width, sourceWidth / (double) sourceHeight, confirm, range, syncing);
            confirm.setEnabled(validSize(targetWidth, targetHeight));
            panel.addView(pairedButtons(neutralButton("取消", dialog::dismiss), confirm), spaced(-1, -2, 12));
            showPanel(dialog, panel, false);
        }

        private EditText dimensionField(String name, int value) {
            EditText input = new EditText(StudioActivity.this);
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            styleField(input, name + "（px）");
            input.setContentDescription(name + "（像素）");
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(7)});
            input.setText(Integer.toString(value));
            return input;
        }

        private int fieldValue(EditText field) {
            return field.length() == 0 ? 0 : Integer.parseInt(field.getText().toString());
        }

        private void watchDimension(EditText edited, EditText other, double ratio,
                                    Button confirm, TextView range, boolean[] syncing) {
            edited.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
                @Override public void afterTextChanged(android.text.Editable text) {
                    if (syncing[0]) return;
                    int value = fieldValue(edited);
                    long paired = Math.max(1, Math.round(value * ratio));
                    syncing[0] = true;
                    other.setText(value == 0 ? "" : Long.toString(Math.min(9_999_999, paired)));
                    syncing[0] = false;
                    boolean valid = value > 0 && value <= MAX_IMAGE_DIMENSION && paired <= MAX_IMAGE_DIMENSION;
                    confirm.setEnabled(valid);
                    range.setTextColor(valid || value == 0 ? muted : dark ? 0xfff09791 : 0xffad4741);
                }
            });
        }
    }
    private void chooseImageFormat(java.util.function.Consumer<StudioMedia.ImageFormat> selected) {
        Dialog dialog = new Dialog(this);
        LinearLayout sheet = dialogContent("生成格式");
        for (StudioMedia.ImageFormat format : StudioMedia.ImageFormat.values()) {
            card(sheet, format.name(), format.detail, "image", () -> {
                dialog.dismiss();
                selected.accept(format);
            });
        }
        addDialogCancel(sheet, dialog);
        showPanel(dialog, sheet, true);
    }

    private void chooseCropRatio(CropView crop, Button anchor) {
        Dialog dialog = new Dialog(this);
        LinearLayout sheet = dialogContent("裁剪比例");
        LinearLayout choices = null;
        CropRatio[] ratios = CropRatio.values();
        for (int i = 0; i < ratios.length; i++) {
            CropRatio ratio = ratios[i];
            if (i % 3 == 0) {
                choices = row();
                choices.setBaselineAligned(false);
                sheet.addView(choices, spaced(-1, dp(46), 10));
            }
            Button option = button(ratio.label, ratio == crop.ratio, () -> {
                crop.setRatio(ratio);
                anchor.setText("比例 · " + ratio.label);
                dialog.dismiss();
            });
            if (ratio != crop.ratio) styleButton(option, ink, track);
            option.setSelected(ratio == crop.ratio);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
            if (i % 3 != 0) params.leftMargin = dp(6);
            choices.addView(option, params);
        }
        for (int i = ratios.length % 3; i > 0 && i < 3; i++) {
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(0, -1, 1);
            gap.leftMargin = dp(6);
            choices.addView(new View(this), gap);
        }
        addDialogCancel(sheet, dialog);
        showPanel(dialog, sheet, true);
    }

    private LinearLayout dialogContent(String title) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(22), dp(22), dp(22), dp(22));
        TextView heading = label(title, 19, ink, true);
        heading.setTypeface(componentFont(750));
        panel.addView(heading);
        return panel;
    }

    private void showPanel(Dialog dialog, LinearLayout panel, boolean bottom) {
        GradientDrawable background = outline(surface, 24);
        if (bottom) background.setCornerRadii(new float[]{dp(24), dp(24), dp(24), dp(24), 0, 0, 0, 0});
        panel.setBackground(background);
        dialog.setContentView(panel);
        dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        dialog.getWindow().setDimAmount(dark ? 0.55f : 0.42f);
        dialog.getWindow().setGravity(bottom ? Gravity.BOTTOM : Gravity.CENTER);
        dialog.show();
        dialog.getWindow().setLayout(bottom ? -1 : Math.min(dp(350), getResources().getDisplayMetrics().widthPixels - dp(32)), -2);
    }

    private void saveImageToGallery(StudioMedia.Item item, String operation, StudioMedia.ImageFormat format, ImageEdit edit) {
        Dialog dialog = new Dialog(this);
        dialog.setCancelable(false);
        LinearLayout panel = dialogContent("正在生成图片");
        TextView heading = (TextView) panel.getChildAt(0);
        TextView status = label("正在读取图片 · 0%", 13, muted, false);
        status.setPadding(0, dp(10), 0, dp(4));
        panel.addView(status);
        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(accent));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(track));
        progress.setMax(100);
        progress.setProgress(0);
        panel.addView(progress, new LinearLayout.LayoutParams(-1, dp(32)));
        Button done = button("完成", true, dialog::dismiss);
        done.setVisibility(View.GONE);
        panel.addView(done, new LinearLayout.LayoutParams(-1, dp(46)));
        showPanel(dialog, panel, false);
        worker.execute(() -> {
            Bitmap original = null, edited = null;
            Uri output = null;
            String error = null;
            try {
                original = StudioMedia.bitmap(item.file(), MAX_IMAGE_DIMENSION);
                updateImageProgress(dialog, status, progress, "正在" + operation, 30);
                edited = edit.apply(original);
                updateImageProgress(dialog, status, progress, "正在写入相册", 60);
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, "咻咿" + operation + "-" + System.currentTimeMillis() + "." + format.extension);
                values.put(MediaStore.MediaColumns.MIME_TYPE, format.mime);
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/咻咿素材");
                values.put(MediaStore.MediaColumns.IS_PENDING, 1);
                output = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (output == null) throw new IOException("无法创建相册图片");
                try (OutputStream stream = requireOutput(getContentResolver().openOutputStream(output))) {
                    StudioMedia.writeImage(edited, format, stream);
                }
                updateImageProgress(dialog, status, progress, "正在更新相册", 90);
                values.clear();
                values.put(MediaStore.MediaColumns.IS_PENDING, 0);
                if (getContentResolver().update(output, values, null, null) != 1) throw new IOException("无法完成相册保存");
            } catch (Exception failure) {
                if (output != null) {
                    try { getContentResolver().delete(output, null, null); } catch (RuntimeException ignored) {}
                }
                error = failure.getMessage() == null ? "请检查存储空间后重试。" : failure.getMessage();
            } finally {
                if (edited != null && edited != original) edited.recycle();
                if (original != null) original.recycle();
            }
            String failure = error;
            runOnUiThread(() -> {
                if (!dialog.isShowing() || isDestroyed()) return;
                heading.setText(failure == null ? "已保存到相册" : "未能保存图片");
                status.setText(failure == null ? "咻咿素材 · " + format.name() + " · 100%" : failure);
                if (failure == null) progress.setProgress(100);
                else progress.setVisibility(View.GONE);
                done.setVisibility(View.VISIBLE);
                dialog.setCancelable(true);
            });
        });
    }

    private static OutputStream requireOutput(OutputStream stream) throws IOException {
        if (stream == null) throw new IOException("无法写入相册图片");
        return stream;
    }

    private void updateImageProgress(Dialog dialog, TextView status, ProgressBar progress, String step, int value) {
        runOnUiThread(() -> {
            if (!dialog.isShowing() || isDestroyed()) return;
            progress.setProgress(value);
            status.setText(step + " · " + value + "%");
        });
    }

    private enum CropRatio {
        FREE("自由", 0, 0), ORIGINAL("原图", 0, 0), SQUARE("1:1", 1, 1),
        FOUR_THREE("4:3", 4, 3), THREE_FOUR("3:4", 3, 4),
        WIDE("16:9", 16, 9), TALL("9:16", 9, 16);

        final String label;
        final int width, height;
        CropRatio(String label, int width, int height) { this.label = label; this.width = width; this.height = height; }
    }

    private static android.graphics.Rect cropPixels(RectF box, CropRatio ratio, int width, int height) throws IOException {
        int left = Math.min(width - 1, Math.round(box.left * width));
        int top = Math.min(height - 1, Math.round(box.top * height));
        int w = Math.max(1, Math.round(box.right * width) - left);
        int h = Math.max(1, Math.round(box.bottom * height) - top);
        if (ratio.width > 0) {
            int units = Math.min(w / ratio.width, h / ratio.height);
            if (width < ratio.width || height < ratio.height) throw new IOException("图片尺寸太小，无法使用此比例");
            w = Math.max(1, units) * ratio.width;
            h = Math.max(1, units) * ratio.height;
            left = Math.max(0, Math.min(width - w, Math.round(box.centerX() * width - w / 2f)));
            top = Math.max(0, Math.min(height - h, Math.round(box.centerY() * height - h / 2f)));
        }
        return new android.graphics.Rect(left, top, left + w, top + h);
    }

    private final class CropView extends View {
        Bitmap bitmap;
        final RectF selection = new RectF(0, 0, 1, 1);
        final RectF bounds = new RectF();
        final RectF dragStart = new RectF();
        final Paint paint = new Paint(3);
        final boolean selectable;
        CropRatio ratio = CropRatio.FREE;
        float x, y, anchorX, anchorY;
        boolean moving;
        CropView(boolean selectable) { super(StudioActivity.this); this.selectable = selectable; }

        void setRatio(CropRatio selected) {
            ratio = selected;
            float proportion = normalizedRatio();
            float width = proportion > 0 ? Math.min(1, proportion) : 1;
            float height = proportion > 0 ? Math.min(1, 1 / proportion) : 1;
            selection.set((1 - width) / 2, (1 - height) / 2, (1 + width) / 2, (1 + height) / 2);
            invalidate();
        }

        private float normalizedRatio() {
            if (ratio == CropRatio.FREE) return 0;
            if (ratio == CropRatio.ORIGINAL || bitmap == null) return 1;
            return ratio.width * (float) bitmap.getHeight() / (ratio.height * bitmap.getWidth());
        }

        @Override protected void onDraw(Canvas canvas) {
            if (bitmap == null) return;
            int pad = selectable ? dp(22) : 0;
            float scale = Math.min((getWidth() - 2 * pad) / (float) bitmap.getWidth(),
                    (getHeight() - 2 * pad) / (float) bitmap.getHeight());
            float w = bitmap.getWidth() * scale, h = bitmap.getHeight() * scale;
            bounds.set((getWidth() - w) / 2, (getHeight() - h) / 2, (getWidth() + w) / 2, (getHeight() + h) / 2);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawBitmap(bitmap, null, bounds, paint);
            if (selectable) {
                RectF chosen = new RectF(bounds.left + w * selection.left, bounds.top + h * selection.top,
                        bounds.left + w * selection.right, bounds.top + h * selection.bottom);
                canvas.save();
                canvas.clipOutRect(chosen);
                canvas.drawColor(0x99000000);
                canvas.restore();
                paint.setColor(Color.WHITE);
                paint.setStrokeWidth(dp(2));
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawRect(chosen, paint);
                paint.setColor(0xAAFFFFFF);
                paint.setStrokeWidth(Math.max(1, dp(1)));
                for (int i = 1; i < 3; i++) {
                    float column = chosen.left + chosen.width() * i / 3;
                    float row = chosen.top + chosen.height() * i / 3;
                    canvas.drawLine(column, chosen.top, column, chosen.bottom, paint);
                    canvas.drawLine(chosen.left, row, chosen.right, row, paint);
                }
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.WHITE);
                int radius = dp(4);
                canvas.drawCircle(chosen.left, chosen.top, radius, paint);
                canvas.drawCircle(chosen.left, chosen.bottom, radius, paint);
                canvas.drawCircle(chosen.right, chosen.top, radius, paint);
                canvas.drawCircle(chosen.right, chosen.bottom, radius, paint);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!selectable || bounds.isEmpty()) return false;
            float fx = clamp((event.getX() - bounds.left) / bounds.width(), 0, 1);
            float fy = clamp((event.getY() - bounds.top) / bounds.height(), 0, 1);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    x = fx;
                    y = fy;
                    dragStart.set(selection);
                    float nearestX = fx < selection.centerX() ? selection.left : selection.right;
                    float nearestY = fy < selection.centerY() ? selection.top : selection.bottom;
                    boolean corner = Math.abs(fx - nearestX) * bounds.width() <= dp(25)
                            && Math.abs(fy - nearestY) * bounds.height() <= dp(25);
                    boolean fillsImage = selection.width() >= 1 && selection.height() >= 1;
                    moving = !corner && !fillsImage && selection.contains(fx, fy);
                    anchorX = corner ? (nearestX == selection.left ? selection.right : selection.left) : x;
                    anchorY = corner ? (nearestY == selection.top ? selection.bottom : selection.top) : y;
                }
                case MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    if (Math.abs(x - fx) * bounds.width() >= dp(2) || Math.abs(y - fy) * bounds.height() >= dp(2)) {
                        if (moving) {
                            selection.set(dragStart);
                            selection.offset(clamp(fx - x, -dragStart.left, 1 - dragStart.right),
                                    clamp(fy - y, -dragStart.top, 1 - dragStart.bottom));
                        } else resize(fx, fy);
                        invalidate();
                    }
                    if (event.getActionMasked() == MotionEvent.ACTION_UP) performClick();
                }
            }
            return true;
        }

        private void resize(float fx, float fy) {
            float dx = fx - anchorX, dy = fy - anchorY;
            float proportion = normalizedRatio();
            if (proportion > 0) {
                float maxWidth = dx < 0 ? anchorX : 1 - anchorX;
                float maxHeight = dy < 0 ? anchorY : 1 - anchorY;
                float width = Math.min(Math.max(Math.abs(dx), Math.abs(dy) * proportion),
                        Math.min(maxWidth, maxHeight * proportion));
                dx = Math.copySign(width, dx);
                dy = Math.copySign(width / proportion, dy);
            }
            if (Math.abs(dx) * bounds.width() < dp(14) || Math.abs(dy) * bounds.height() < dp(14)) return;
            selection.set(Math.min(anchorX, anchorX + dx), Math.min(anchorY, anchorY + dy),
                    Math.max(anchorX, anchorX + dx), Math.max(anchorY, anchorY + dy));
        }

        private float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }
        @Override public boolean performClick() { return super.performClick(); }
    }

    private void editVideo(Tool tool, StudioMedia.Item item) {
        VideoView video = video(item);
        SeekBar start = timeline(), end = timeline();
        FrameScrub scrub = tool == Tool.FRAME ? new FrameScrub(item, video, start) : null;
        start.setContentDescription(scrub == null ? "起点" : "截帧位置");
        start.setEnabled(false);
        LinearLayout controls = editorControls();
        TextView first = label(tool == Tool.TRIM ? "起点" : "截帧位置", 13, ink, true);
        TextView last = label("终点", 13, ink, true);
        Button save = button(scrub == null ? "生成视频" : "生成", true, () -> {
            if (scrub == null) {
                int from = start.getProgress(), to = end.getProgress();
                if (from >= to) { toast("终点需要晚于起点"); return; }
                video.pause();
                enqueue(tool.name, "mp4", out -> StudioMedia.trim(item.file(), out, from * 1000L, to * 1000L));
            } else {
                int position = scrub.pauseAtCurrentPosition();
                chooseImageFormat(format -> enqueue(tool.name, format.extension, out -> {
                    Bitmap frame = StudioMedia.videoFrame(item.file(), position * 1000L, 0);
                    try (OutputStream stream = Files.newOutputStream(out.toPath())) {
                        StudioMedia.writeImage(frame, format, stream);
                    } finally { frame.recycle(); }
                }));
            }
        });
        save.setEnabled(false);
        LinearLayout strip = row();
        controls.addView(strip);
        controls.addView(first);
        controls.addView(start);
        if (tool == Tool.TRIM) {
            controls.addView(last);
            controls.addView(end);
            controls.addView(label("导出起点会对齐前一个视频关键帧", 12, muted, false));
        }
        Button playback = neutralButton("播放 / 暂停", () -> {
            if (scrub != null) scrub.togglePlayback();
            else if (video.isPlaying()) video.pause();
            else video.start();
        });
        if (scrub != null) playback.setEnabled(false);
        controls.addView(pairedButtons(playback, save), spaced(-1, -2, 10));
        seek(start, (progress, user) -> {
            first.setText((tool == Tool.TRIM ? "起点 " : "截帧位置 ") + time(progress));
            if (user) {
                if (scrub != null) scrub.show(progress);
                else { video.pause(); video.seekTo(progress); }
            }
        });
        seek(end, (progress, user) -> last.setText("终点 " + time(progress)));
        video.setOnPreparedListener(mediaPlayer -> {
            int duration = video.getDuration();
            start.setMax(Math.max(0, duration - 1));
            start.setEnabled(duration > 0);
            if (scrub != null && duration > 0) {
                scrub.player = mediaPlayer;
                playback.setEnabled(true);
                first.setText("截帧位置 " + time(start.getProgress()));
                scrub.show(start.getProgress());
            }
            end.setMax(Math.max(0, duration));
            end.setProgress(duration);
            save.setEnabled(duration > 0);
            for (int i = 0; i < 5 && duration > 0; i++) {
                int position = Math.round((duration - 1) * i / 4f);
                ImageView cover = new ImageView(this);
                cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
                cover.setBackground(shape(track, 8));
                cover.setClipToOutline(true);
                cover.setContentDescription("跳到 " + time(position));
                cover.setOnClickListener(v -> {
                    start.setProgress(position);
                    if (scrub != null) scrub.show(position);
                    else { video.pause(); video.seekTo(position); }
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(40), 1);
                params.setMargins(0, dp(5), dp(2), dp(8));
                strip.addView(cover, params);
                thumbnails.execute(() -> {
                    try {
                        Bitmap image = StudioMedia.videoFrame(item.file(), position * 1000L, 128);
                        runOnUiThread(() -> { if (cover.isAttachedToWindow()) cover.setImageBitmap(image); });
                    } catch (Exception ignored) {}
                });
            }
        });
    }

    private final class FrameScrub {
        final StudioMedia.Item item;
        final VideoView video;
        final SeekBar timeline;
        final ImageView preview = imageView();
        final Runnable playbackTick = this::updatePlaybackProgress;
        android.media.MediaPlayer player;
        int requested;
        boolean decoding, trackingPlayback;

        FrameScrub(StudioMedia.Item item, VideoView video, SeekBar timeline) {
            this.item = item;
            this.video = video;
            this.timeline = timeline;
            video.pause();
            preview.setBackgroundColor(Color.BLACK);
            preview.setContentDescription("截帧预览");
            ((FrameLayout) video.getParent()).addView(preview, new FrameLayout.LayoutParams(-1, -1));
            video.setOnCompletionListener(ignored -> {
                timeline.setProgress(timeline.getMax());
                show(timeline.getProgress());
            });
        }

        void show(int position) {
            trackingPlayback = false;
            timeline.removeCallbacks(playbackTick);
            video.pause();
            preview.setVisibility(View.VISIBLE);
            requested = position;
            if (!decoding) decode(position);
        }

        private void decode(int position) {
            decoding = true;
            thumbnails.execute(() -> {
                Bitmap frame = null;
                try { frame = StudioMedia.videoFrame(item.file(), position * 1000L, 720, true); }
                catch (Exception ignored) {}
                Bitmap result = frame;
                runOnUiThread(() -> {
                    decoding = false;
                    if (!preview.isAttachedToWindow() || isDestroyed() || preview.getVisibility() != View.VISIBLE) {
                        if (result != null) result.recycle();
                        return;
                    }
                    if (result != null) preview.setImageBitmap(result);
                    if (requested != position) decode(requested);
                    else if (result == null) toast("无法预览这一帧");
                });
            });
        }

        void togglePlayback() {
            if (trackingPlayback) {
                pauseAtCurrentPosition();
                return;
            }
            preview.setVisibility(View.INVISIBLE);
            int position = timeline.getProgress();
            try { player.seekTo(position, android.media.MediaPlayer.SEEK_CLOSEST); }
            catch (IllegalStateException released) { video.seekTo(position); }
            video.start();
            trackingPlayback = true;
            timeline.post(playbackTick);
        }

        private void updatePlaybackProgress() {
            if (!trackingPlayback || !timeline.isAttachedToWindow()) return;
            if (timeline.getWindowVisibility() != View.VISIBLE) {
                pauseAtCurrentPosition();
                return;
            }
            if (video.isPlaying()) updatePosition();
            timeline.postDelayed(playbackTick, 100);
        }

        private void updatePosition() {
            timeline.setProgress(Math.min(timeline.getMax(), Math.max(0, video.getCurrentPosition())));
        }

        int pauseAtCurrentPosition() {
            if (trackingPlayback) {
                updatePosition();
                show(timeline.getProgress());
            }
            return timeline.getProgress();
        }
    }

    private void editAnimation(Tool tool, StudioMedia.Item item) {
        ImageView frameView = imageView();
        body.addView(frameView, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout container = editorControls();
        TextView status = label("正在读取动图帧…", 13, muted, true);
        container.addView(status);
        SeekBar slider = timeline();
        container.addView(slider);
        Button previous = neutralButton("上一帧", () -> slider.setProgress(slider.getProgress() - 1));
        Button next = neutralButton("下一帧", () -> slider.setProgress(slider.getProgress() + 1));
        previous.setEnabled(false);
        next.setEnabled(false);
        container.addView(pairedButtons(previous, next));
        worker.execute(() -> {
            try {
                StudioMedia.Animation animation = new StudioMedia.Animation(item);
                runOnUiThread(() -> {
                    if (!frameView.isAttachedToWindow()) return;
                    slider.setMax(animation.count() - 1);
                    java.util.function.IntConsumer render = index -> {
                        status.setText("第 " + (index + 1) + " / " + animation.count() + " 帧");
                        previous.setEnabled(index > 0);
                        next.setEnabled(index + 1 < animation.count());
                        worker.execute(() -> {
                            try {
                                if (slider.getProgress() != index) return;
                                Bitmap frame = animation.frame(index);
                                runOnUiThread(() -> {
                                    if (frameView.isAttachedToWindow() && slider.getProgress() == index) frameView.setImageBitmap(frame);
                                    else frame.recycle();
                                });
                            } catch (Exception error) { runOnUiThread(() -> toast("无法读取这一帧")); }
                        });
                    };
                    seek(slider, (index, user) -> render.accept(index));
                    render.accept(0);
                    if (tool == Tool.GIF) container.addView(button("生成 PNG", true, () -> {
                        int index = slider.getProgress();
                        enqueue(tool.name, "png", out -> {
                            Bitmap frame = animation.frame(index);
                            try { StudioMedia.png(frame, out); } finally { frame.recycle(); }
                        });
                    }), spaced(-1, dp(44), 8));
                });
            } catch (Exception error) { runOnUiThread(() -> status.setText("无法读取动图帧")); }
        });
    }

    private LinearLayout editorControls() {
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(12), dp(12), dp(12), dp(12));
        controls.setBackground(outline(surface, 16));
        body.addView(controls, spaced(-1, -2, 10));
        return controls;
    }

    private SeekBar timeline() {
        SeekBar bar = new SeekBar(this);
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(track));
        bar.setThumbTintList(ColorStateList.valueOf(accent));
        bar.setMinimumHeight(dp(32));
        return bar;
    }

    private static String time(int milliseconds) {
        return String.format(Locale.ROOT, "%02d:%02d.%03d", milliseconds / 60000, milliseconds / 1000 % 60, milliseconds % 1000);
    }

    private interface SeekChange { void update(int value, boolean fromUser); }
    private static void seek(SeekBar bar, SeekChange listener) {
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) { listener.update(progress, fromUser); }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
    }

    private void enqueue(String name, String extension, Process process) {
        File file = new File(outputs, name + "-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().substring(0, 6)
                + "." + extension);
        Job job = new Job(name, file, true);
        jobs.add(0, job);
        showQueue();
        worker.execute(() -> {
            File staging = new File(outputs, "." + file.getName());
            boolean success = false;
            try {
                if (!outputs.isDirectory() && !outputs.mkdirs()) throw new IOException("无法创建处理目录");
                process.write(staging);
                if (staging.length() == 0) throw new IOException("未生成结果");
                Files.move(staging.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
                success = true;
            } catch (Exception ignored) {
            } finally { staging.delete(); }
            boolean failed = !success;
            runOnUiThread(() -> { job.pending = false; job.failed = failed; if (queueOpen && !isDestroyed()) showQueue(); });
        });
    }

    private void showQueue() {
        screen("处理队列", null, null, null, 2, true);
        List<File> finished = new ArrayList<>();
        for (Job job : jobs) {
            String type = extension(job.file);
            String format = type.toUpperCase(Locale.ROOT);
            LinearLayout entry = card(body, job.name, job.pending ? "处理中…" : job.failed ? "处理失败" : "已完成 · " + format,
                    job.pending ? "layers" : "image", job.pending || job.failed ? null : () -> {
                        showPreview(Collections.singletonList(new StudioMedia.Item(job.file, type)),
                                0, this::showQueue, true);
                    });
            if (job.pending) {
                ProgressBar progress = new ProgressBar(this);
                progress.setIndeterminateTintList(ColorStateList.valueOf(accent));
                entry.addView(progress, new LinearLayout.LayoutParams(dp(24), dp(24)));
            } else if (!job.failed) {
                finished.add(job.file);
                entry.addView(button("导出", false, () -> export(Collections.singletonList(job.file), false)),
                        new LinearLayout.LayoutParams(dp(59), dp(41)));
            }
        }
        if (jobs.isEmpty()) {
            TextView empty = label("还没有处理任务", 14, muted, false);
            empty.setGravity(Gravity.CENTER);
            body.addView(empty, spaced(-1, dp(64), 10));
        }
        if (!finished.isEmpty()) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(48));
            params.topMargin = dp(18);
            body.addView(button("导出已完成", true, () -> export(finished, true)), params);
        }
    }

    private void export(List<File> files, boolean zip) {
        exportRequest = new ExportRequest(files, zip);
        String name = zip ? "咻咿素材-" + System.currentTimeMillis() + ".zip" : files.get(0).getName();
        String mime = zip ? "application/zip" : switch (extension(files.get(0))) {
            case "mp4" -> "video/mp4";
            case "jpg" -> "image/jpeg";
            case "webp" -> "image/webp";
            default -> "image/png";
        };
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(mime).putExtra(Intent.EXTRA_TITLE, name), EXPORT);
        } catch (android.content.ActivityNotFoundException error) { toast("此设备没有可用的文件选择器"); }
    }

    private static String extension(File file) {
        String name = file.getName();
        return name.substring(name.lastIndexOf('.') + 1);
    }

    private void writeExport(Uri uri, ExportRequest request) {
        toast("正在导出…");
        worker.execute(() -> {
            String result;
            try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) throw new IOException("无法写入所选位置");
                if (request.zip) {
                    try (ZipOutputStream zip = new ZipOutputStream(output)) {
                        HashSet<String> names = new HashSet<>();
                        for (File file : request.files) {
                            String name = file.getName();
                            for (int suffix = 2; !names.add(name); suffix++) {
                                int dot = file.getName().lastIndexOf('.');
                                name = file.getName().substring(0, dot) + "-" + suffix + file.getName().substring(dot);
                            }
                            zip.putNextEntry(new ZipEntry(name));
                            Files.copy(file.toPath(), zip);
                            zip.closeEntry();
                        }
                    }
                } else Files.copy(request.files.get(0).toPath(), output);
                result = "导出成功";
            } catch (Exception error) { result = "导出失败，请检查所选位置"; }
            String message = result;
            runOnUiThread(() -> toast(message));
        });
    }

    private int dp(float value) { return (int) (getResources().getDisplayMetrics().density * value + 0.5f); }
    private void toast(String text) { if (!isFinishing() && !isDestroyed()) Toast.makeText(this, text, Toast.LENGTH_SHORT).show(); }
    private GradientDrawable shape(int fill, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        return shape;
    }
    private GradientDrawable outline(int fill, int radius) {
        GradientDrawable shape = shape(fill, radius);
        shape.setStroke(1, line);
        return shape;
    }
    private android.graphics.Typeface componentFont(int weight) {
        android.graphics.Typeface cached = fonts.get(weight);
        if (cached != null) return cached;
        try {
            if (fontSource == null) fontSource = new android.graphics.fonts.Font.Builder(getAssets(), "NotoSansSC.ttf").build();
            android.graphics.fonts.Font weighted = new android.graphics.fonts.Font.Builder(fontSource)
                    .setFontVariationSettings("'wght' " + weight).setWeight(weight).build();
            android.graphics.fonts.FontFamily family = new android.graphics.fonts.FontFamily.Builder(weighted).build();
            cached = new android.graphics.Typeface.CustomFallbackBuilder(family).setStyle(weighted.getStyle()).build();
        } catch (IOException error) {
            cached = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, weight, false);
        }
        fonts.put(weight, cached);
        return cached;
    }

    private void pressFeedback(View view) {
        view.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN && v.isEnabled())
                v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start();
            else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL)
                v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
            return false;
        });
    }
    private TextView label(String text, int size, int color, boolean strong) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setTypeface(componentFont(strong ? 700 : 450));
        label.setIncludeFontPadding(false);
        return label;
    }
    private Button button(String title, boolean primary, Runnable action) {
        Button button = new Button(this);
        button.setText(title);
        button.setTextSize(13);
        button.setTypeface(componentFont(650));
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(8), 0, dp(8), 0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setIncludeFontPadding(false);
        styleButton(button, primary ? Color.WHITE : accent, primary ? accent : pale);
        button.setStateListAnimator(null);
        if (action != null) button.setOnClickListener(v -> action.run());
        pressFeedback(button);
        return button;
    }

    private void styleButton(Button button, int text, int fill) {
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        button.setTextColor(new ColorStateList(states, new int[]{hint, text}));
        android.graphics.drawable.StateListDrawable background = new android.graphics.drawable.StateListDrawable();
        background.addState(states[0], shape(track, 12));
        background.addState(states[1], shape(fill, 12));
        button.setBackground(background);
    }

    private Button neutralButton(String title, Runnable action) {
        Button button = button(title, false, action);
        styleButton(button, ink, track);
        return button;
    }

    private void addDialogCancel(LinearLayout panel, Dialog dialog) {
        panel.addView(neutralButton("取消", dialog::dismiss), spaced(-1, dp(44), 12));
    }

    private LinearLayout pairedButtons(Button left, Button right) {
        LinearLayout pair = row();
        pair.addView(left, new LinearLayout.LayoutParams(0, dp(44), 1));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, dp(44), 1);
        second.leftMargin = dp(8);
        pair.addView(right, second);
        return pair;
    }

    private LinearLayout.LayoutParams spaced(int width, int height, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.topMargin = dp(top);
        return params;
    }

    private void styleField(EditText field, String placeholder) {
        field.setSingleLine(true);
        field.setTextSize(14);
        field.setTextColor(ink);
        field.setHintTextColor(hint);
        field.setHint(placeholder);
        field.setTypeface(componentFont(450));
        field.setPadding(dp(12), 0, dp(12), 0);
        field.setBackground(shape(track, 12));
    }

    private ImageView icon(int res, int color) {
        ImageView image = new ImageView(this);
        image.setImageResource(res);
        image.setColorFilter(color);
        return image;
    }

    private ImageView iconButton(int res, String description, Runnable action) {
        ImageView image = icon(res, ink);
        int horizontal = res == R.drawable.extract_back ? 8 : 10;
        image.setPadding(dp(horizontal), dp(10), dp(horizontal), dp(10));
        image.setContentDescription(description);
        image.setOnClickListener(v -> action.run());
        pressFeedback(image);
        return image;
    }
    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }
    private void section(String title) {
        TextView heading = label(title, 14, ink, true);
        heading.setTypeface(componentFont(750));
        heading.setPadding(0, dp(14), 0, dp(10));
        body.addView(heading);
    }

    private View iconBadge(String type, int size) {
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(shape(pale, 12));
        View symbol = switch (type) {
            case "folder" -> icon(R.drawable.library_folder, accent);
            case "storage" -> icon(R.drawable.blue_storage, accent);
            default -> new Glyph(type, accent);
        };
        badge.addView(symbol, new FrameLayout.LayoutParams(dp(size - 16), dp(size - 16), Gravity.CENTER));
        return badge;
    }

    private LinearLayout card(LinearLayout target, String title, String detail, String icon, Runnable action) {
        LinearLayout entry = componentRow(title, detail, icon, action);
        entry.setBackground(outline(surface, 16));
        target.addView(entry, spaced(-1, -2, 8));
        return entry;
    }

    private LinearLayout componentRow(String title, String detail, String type, Runnable action) {
        LinearLayout entry = row();
        entry.setPadding(dp(12), dp(11), dp(12), dp(11));
        entry.setMinimumHeight(dp(66));
        entry.addView(iconBadge(type, 42), new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(dp(11), 0, dp(8), 0);
        entry.addView(words, params);
        TextView heading = label(title, 14, ink, true);
        heading.setTypeface(componentFont(750));
        words.addView(heading);
        if (!detail.isEmpty()) {
            TextView description = label(detail, 12, muted, false);
            description.setPadding(0, dp(3), 0, 0);
            words.addView(description);
        }
        if (action != null) {
            entry.setOnClickListener(v -> action.run());
            pressFeedback(entry);
            entry.addView(icon(R.drawable.home_chevron, muted), new LinearLayout.LayoutParams(dp(16), dp(16)));
        }
        return entry;
    }

    private final class Glyph extends View {
        final String type;
        final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        Glyph(String type, int color) { super(StudioActivity.this); this.type = type; pen.setColor(color); }
        @Override protected void onDraw(Canvas canvas) {
            canvas.save();
            canvas.scale(getWidth() / 24f, getHeight() / 24f);
            pen.setStrokeWidth(1.7f);
            pen.setStrokeJoin(Paint.Join.ROUND);
            pen.setStrokeCap(Paint.Cap.ROUND);
            pen.setStyle(Paint.Style.STROKE);
            switch (type) {
                case "crop" -> { path(canvas, 6, 2, 6, 18, 22, 18); path(canvas, 2, 6, 18, 6, 18, 22); }
                case "size" -> { canvas.drawRoundRect(3, 3, 21, 21, 2, 2, pen); path(canvas, 8, 16, 16, 8, 12, 8); path(canvas, 16, 8, 16, 12); }
                case "frame" -> { canvas.drawRoundRect(2, 5, 22, 19, 2, 2, pen); path(canvas, 10, 9, 16, 12, 10, 15, 10, 9); }
                case "trim" -> { canvas.drawCircle(6, 17, 3, pen); canvas.drawCircle(18, 17, 3, pen); path(canvas, 8, 15, 19, 4); path(canvas, 16, 15, 5, 4); }
                case "layers" -> { path(canvas, 2, 8, 12, 3, 22, 8, 12, 13, 2, 8); path(canvas, 2, 13, 12, 18, 22, 13); path(canvas, 2, 18, 12, 23, 22, 18); }
                case "phone" -> { canvas.drawRoundRect(6, 2, 18, 22, 2, 2, pen); canvas.drawLine(10, 18, 14, 18, pen); }
                default -> { canvas.drawRoundRect(2, 4, 22, 20, 2, 2, pen); canvas.drawCircle(8, 9, 1.4f, pen); path(canvas, 3, 17, 10, 12, 14, 15, 18, 10, 22, 14); }
            }
            canvas.restore();
        }
        private void path(Canvas canvas, float... coordinates) {
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(coordinates[0], coordinates[1]);
            for (int i = 2; i < coordinates.length; i += 2) path.lineTo(coordinates[i], coordinates[i + 1]);
            canvas.drawPath(path, pen);
        }
    }

    @Override public void onBackPressed() {
        if (back != null) back.run();
        else super.onBackPressed();
    }

    @Override protected void onPause() {
        if (playing != null) playing.pause();
        if (animated != null) animated.stop();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (animated != null) animated.start();
    }

    @Override protected void onDestroy() {
        if (playing != null) playing.stopPlayback();
        thumbnails.shutdownNow();
        worker.shutdown();
        super.onDestroy();
    }
}
