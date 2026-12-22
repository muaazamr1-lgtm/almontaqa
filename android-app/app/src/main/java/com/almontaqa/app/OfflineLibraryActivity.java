package com.almontaqa.app;

import android.content.Intent;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class OfflineLibraryActivity extends AppCompatActivity {

    private boolean isDark;
    private long userId;
    private boolean isChildView;
    private String filterMode = "all"; // all | video | audio

    private TextView storageMetaView;
    private TextView emptyView;
    private RecyclerView recyclerView;
    private OfflineAdapter adapter;
    private final List<OfflineStore.OfflineItem> allItems = new ArrayList<>();
    private final List<OfflineStore.OfflineItem> shownItems = new ArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private TextView filterAllBtn, filterVideoBtn, filterAudioBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        isDark = OfflineStore.isDarkTheme(this);
        userId = OfflineStore.getCurrentUserId(this);
        isChildView = OfflineStore.isChildView(this);

        int bgColor = color(isDark ? "#090B0F" : "#F8FAFC");
        getWindow().setStatusBarColor(bgColor);
        getWindow().setNavigationBarColor(bgColor);
        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(!isDark);
        controller.setAppearanceLightNavigationBars(!isDark);

        buildUi();
        reloadData();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reloadData();
    }

    private int color(String hex) {
        return Color.parseColor(hex);
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()
        ));
    }

    private GradientDrawable roundBox(String fill, String stroke, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color(fill));
        gd.setCornerRadius(dp(radiusDp));
        if (stroke != null) gd.setStroke(dp(1), color(stroke));
        return gd;
    }

    private TextView makeFilterBtn(String label, String mode) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(14), dp(8), dp(14), dp(8));
        tv.setOnClickListener(v -> {
            filterMode = mode;
            updateFilterStyles();
            applyFilter();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMarginEnd(dp(8));
        tv.setLayoutParams(lp);
        return tv;
    }

    private void updateFilterStyles() {
        styleFilter(filterAllBtn, "all".equals(filterMode));
        styleFilter(filterVideoBtn, "video".equals(filterMode));
        styleFilter(filterAudioBtn, "audio".equals(filterMode));
    }

    private void styleFilter(TextView tv, boolean active) {
        if (active) {
            tv.setBackground(roundBox(isDark ? "#F8FAFC" : "#0F172A", null, 10));
            tv.setTextColor(color(isDark ? "#090B0F" : "#FFFFFF"));
        } else {
            tv.setBackground(roundBox(isDark ? "#171B24" : "#FFFFFF", isDark ? "#27303F" : "#E2E8F0", 10));
            tv.setTextColor(color(isDark ? "#CBD5E1" : "#334155"));
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(color(isDark ? "#090B0F" : "#F8FAFC"));

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(14), dp(16), dp(14));
        header.setBackgroundColor(color(isDark ? "#11141B" : "#FFFFFF"));

        TextView backBtn = new TextView(this);
        backBtn.setText("رجوع");
        backBtn.setTextSize(13f);
        backBtn.setTypeface(null, Typeface.BOLD);
        backBtn.setTextColor(color(isDark ? "#F1F5F9" : "#0F172A"));
        backBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
        backBtn.setBackground(roundBox(isDark ? "#171B24" : "#F4F6F9", isDark ? "#2A3445" : "#E2E8F0", 10));
        backBtn.setOnClickListener(v -> finish());
        header.addView(backBtn);

        LinearLayout titleWrap = new LinearLayout(this);
        titleWrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams twp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        twp.setMarginStart(dp(12));
        titleWrap.setLayoutParams(twp);

        TextView title = new TextView(this);
        title.setText(R.string.offline_title);
        title.setTextSize(18f);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(color(isDark ? "#F8FAFC" : "#0F172A"));
        titleWrap.addView(title);

        storageMetaView = new TextView(this);
        storageMetaView.setTextSize(12f);
        storageMetaView.setTextColor(color(isDark ? "#8B98AB" : "#64748B"));
        titleWrap.addView(storageMetaView);

        header.addView(titleWrap);
        root.addView(header);

        // Divider
        View divider = new View(this);
        divider.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
        divider.setBackgroundColor(color(isDark ? "#1F2633" : "#E2E8F0"));
        root.addView(divider);

        // Filters
        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setPadding(dp(16), dp(14), dp(16), dp(8));
        filterAllBtn = makeFilterBtn("الكل", "all");
        filterVideoBtn = makeFilterBtn("فيديو", "video");
        filterAudioBtn = makeFilterBtn("صوت فقط", "audio");
        filterRow.addView(filterAllBtn);
        filterRow.addView(filterVideoBtn);
        filterRow.addView(filterAudioBtn);
        updateFilterStyles();
        root.addView(filterRow);

        // Empty state
        emptyView = new TextView(this);
        emptyView.setText("لا توجد ملفات محمّلة أوفلاين بعد.\nاضغط على أيقونة التحميل في أي فيديو داخل مكتبتك لمشاهدته لاحقًا بدون إنترنت.");
        emptyView.setTextSize(14f);
        emptyView.setTextColor(color(isDark ? "#8B98AB" : "#64748B"));
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(28), dp(56), dp(28), dp(56));
        emptyView.setVisibility(View.GONE);
        root.addView(emptyView);

        // RecyclerView
        recyclerView = new RecyclerView(this);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setPadding(dp(16), dp(6), dp(16), dp(24));
        recyclerView.setClipToPadding(false);
        adapter = new OfflineAdapter();
        recyclerView.setAdapter(adapter);
        root.addView(recyclerView, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
    }

    private void reloadData() {
        allItems.clear();
        allItems.addAll(OfflineStore.listItems(this, userId));
        long totalBytes = 0L;
        for (OfflineStore.OfflineItem it : allItems) totalBytes += it.fileSizeBytes;
        storageMetaView.setText(allItems.size() + " ملف · " + OfflineStore.formatBytes(totalBytes));
        applyFilter();
    }

    private void applyFilter() {
        shownItems.clear();
        for (OfflineStore.OfflineItem it : allItems) {
            if ("video".equals(filterMode) && it.isAudioOnly) continue;
            if ("audio".equals(filterMode) && !it.isAudioOnly) continue;
            shownItems.add(it);
        }
        emptyView.setVisibility(shownItems.isEmpty() ? View.VISIBLE : View.GONE);
        recyclerView.setVisibility(shownItems.isEmpty() ? View.GONE : View.VISIBLE);
        adapter.notifyDataSetChanged();
    }

    private void openOfflineItem(OfflineStore.OfflineItem item) {
        Intent i = new Intent(this, NativePlayerActivity.class);
        i.putExtra(NativePlayerActivity.EXTRA_VIDEO_ID, item.videoId);
        i.putExtra(NativePlayerActivity.EXTRA_TITLE, item.title);
        i.putExtra(NativePlayerActivity.EXTRA_CHANNEL, item.channel);
        i.putExtra(NativePlayerActivity.EXTRA_CATEGORY, item.category);
        i.putExtra(NativePlayerActivity.EXTRA_LIBRARY_TYPE, item.libraryType);
        if (item.playlistId != null) i.putExtra(NativePlayerActivity.EXTRA_PLAYLIST_ID, item.playlistId);
        i.putExtra(NativePlayerActivity.EXTRA_USER_ID, userId);
        i.putExtra(NativePlayerActivity.EXTRA_DURATION, item.durationSeconds);
        i.putExtra(NativePlayerActivity.EXTRA_OFFLINE_MODE, true);
        startActivity(i);
    }

    private void exportItem(OfflineStore.OfflineItem item) {
        if (isChildView) return;
        Toast.makeText(this, "جارٍ حفظ الملف في الهاتف…", Toast.LENGTH_SHORT).show();
        executor.execute(() -> {
            try {
                Uri uri = OfflineStore.exportToMediaStore(OfflineLibraryActivity.this, item);
                runOnUiThread(() -> Toast.makeText(
                    OfflineLibraryActivity.this,
                    item.isAudioOnly ? "تم الحفظ في الموسيقى (Almontaqa)" : "تم الحفظ في المعرض (Movies/Almontaqa)",
                    Toast.LENGTH_LONG
                ).show());
                if (uri != null) {
                    sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, uri));
                }
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(
                    OfflineLibraryActivity.this,
                    "تعذر الحفظ في الهاتف: " + e.getMessage(),
                    Toast.LENGTH_LONG
                ).show());
            }
        });
    }

    private void confirmDelete(OfflineStore.OfflineItem item) {
        new AlertDialog.Builder(this)
            .setTitle("حذف الملف من الجهاز")
            .setMessage("هل تريد حذف «" + item.title + "» من التحميلات الأوفلاين؟")
            .setPositiveButton("حذف", (d, w) -> {
                OfflineStore.deleteItem(this, userId, item.videoId);
                sendBroadcast(new Intent(DownloadService.BROADCAST_DOWNLOADS_CHANGED).setPackage(getPackageName()));
                reloadData();
                Toast.makeText(this, "تم الحذف وتحرير المساحة", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("إلغاء", null)
            .show();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private final class OfflineAdapter extends RecyclerView.Adapter<OfflineAdapter.VH> {

        class VH extends RecyclerView.ViewHolder {
            ImageView thumb;
            TextView title, meta, badge, exportBtn, deleteBtn;

            VH(View itemView) {
                super(itemView);
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout card = new LinearLayout(parent.getContext());
            card.setOrientation(LinearLayout.VERTICAL);
            card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            card.setBackground(roundBox(isDark ? "#11141B" : "#FFFFFF", isDark ? "#232B39" : "#E2E8F0", 14));
            card.setPadding(dp(12), dp(12), dp(12), dp(12));
            RecyclerView.LayoutParams clp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            clp.bottomMargin = dp(12);
            card.setLayoutParams(clp);

            LinearLayout top = new LinearLayout(parent.getContext());
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            ImageView thumb = new ImageView(parent.getContext());
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(roundBox(isDark ? "#171B24" : "#E2E8F0", null, 10));
            thumb.setClipToOutline(true);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(108), dp(62));
            top.addView(thumb, tlp);

            LinearLayout copy = new LinearLayout(parent.getContext());
            copy.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cpLp.setMarginStart(dp(12));
            copy.setLayoutParams(cpLp);

            TextView title = new TextView(parent.getContext());
            title.setTextSize(14f);
            title.setTypeface(null, Typeface.BOLD);
            title.setTextColor(color(isDark ? "#F1F5F9" : "#0F172A"));
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            copy.addView(title);

            TextView meta = new TextView(parent.getContext());
            meta.setTextSize(12f);
            meta.setTextColor(color(isDark ? "#8B98AB" : "#64748B"));
            meta.setPadding(0, dp(3), 0, 0);
            meta.setMaxLines(1);
            meta.setEllipsize(TextUtils.TruncateAt.END);
            copy.addView(meta);

            TextView badge = new TextView(parent.getContext());
            badge.setTextSize(11f);
            badge.setTypeface(null, Typeface.BOLD);
            badge.setTextColor(color(isDark ? "#5EEAD4" : "#0F766E"));
            badge.setPadding(0, dp(4), 0, 0);
            copy.addView(badge);

            top.addView(copy);
            card.addView(top);

            LinearLayout actions = new LinearLayout(parent.getContext());
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(0, dp(10), 0, 0);

            TextView exportBtn = new TextView(parent.getContext());
            exportBtn.setText("حفظ في الهاتف");
            exportBtn.setTextSize(12.5f);
            exportBtn.setTypeface(null, Typeface.BOLD);
            exportBtn.setTextColor(color(isDark ? "#5EEAD4" : "#0F766E"));
            exportBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
            exportBtn.setBackground(roundBox(isDark ? "#132928" : "#F0FDFA", isDark ? "#1F4B47" : "#CCFBF1", 9));
            LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            exLp.setMarginEnd(dp(8));
            exportBtn.setLayoutParams(exLp);
            if (isChildView) exportBtn.setVisibility(View.GONE);

            TextView deleteBtn = new TextView(parent.getContext());
            deleteBtn.setText("حذف");
            deleteBtn.setTextSize(12.5f);
            deleteBtn.setTypeface(null, Typeface.BOLD);
            deleteBtn.setTextColor(color(isDark ? "#F87171" : "#DC2626"));
            deleteBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
            deleteBtn.setBackground(roundBox(isDark ? "#2E1B1A" : "#FEF2F2", isDark ? "#5A2C2A" : "#FECACA", 9));

            actions.addView(exportBtn);
            actions.addView(deleteBtn);
            card.addView(actions);

            VH vh = new VH(card);
            vh.thumb = thumb;
            vh.title = title;
            vh.meta = meta;
            vh.badge = badge;
            vh.exportBtn = exportBtn;
            vh.deleteBtn = deleteBtn;
            return vh;
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            OfflineStore.OfflineItem item = shownItems.get(position);
            holder.title.setText(item.title);
            holder.meta.setText(item.channel + (item.category.isEmpty() ? "" : " · " + item.category));
            holder.badge.setText(
                item.qualityLabel
                    + " · " + OfflineStore.formatBytes(item.fileSizeBytes)
                    + (item.durationSeconds > 0 ? " · " + OfflineStore.formatDuration(item.durationSeconds) : "")
            );

            if (item.thumbPath != null && new File(item.thumbPath).exists()) {
                holder.thumb.setImageBitmap(BitmapFactory.decodeFile(item.thumbPath));
            } else {
                holder.thumb.setImageDrawable(null);
            }

            holder.itemView.setOnClickListener(v -> openOfflineItem(item));
            holder.exportBtn.setOnClickListener(v -> exportItem(item));
            holder.deleteBtn.setOnClickListener(v -> confirmDelete(item));
        }

        @Override
        public int getItemCount() {
            return shownItems.size();
        }
    }
}
