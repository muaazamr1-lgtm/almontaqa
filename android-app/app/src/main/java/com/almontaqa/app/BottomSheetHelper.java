package com.almontaqa.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.List;

public final class BottomSheetHelper {

    public static final class SheetItem {
        public final String title;
        public final String meta;
        public final boolean selected;

        public SheetItem(String title, String meta, boolean selected) {
            this.title = title != null ? title : "";
            this.meta = meta != null ? meta : "";
            this.selected = selected;
        }
    }

    public interface OnItemSelected {
        void onSelected(int index);
    }

    private BottomSheetHelper() {}

    private static int dp(Activity activity, int v) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, v, activity.getResources().getDisplayMetrics()
        ));
    }

    public static void showOptionSheet(
        Activity activity,
        String title,
        String subtitle,
        List<SheetItem> items,
        OnItemSelected listener
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || items == null || items.isEmpty()) {
            return;
        }
        boolean isDark = (activity instanceof NativePlayerActivity) || OfflineStore.isDarkTheme(activity);

        int surfaceColor = Color.parseColor(isDark ? "#111622" : "#FFFFFF");
        int borderColor = Color.parseColor(isDark ? "#1E293B" : "#E2E8F0");
        int handleColor = Color.parseColor(isDark ? "#334155" : "#CBD5E1");
        int titleColor = Color.parseColor(isDark ? "#F8FAFC" : "#0F172A");
        int subColor = Color.parseColor(isDark ? "#94A3B8" : "#64748B");
        int itemTextColor = Color.parseColor(isDark ? "#E2E8F0" : "#1E293B");
        int selectedColor = Color.parseColor(isDark ? "#2DD4BF" : "#0D9488");
        int selectedBgColor = Color.parseColor(isDark ? "#11282B" : "#F0FDFA");
        int rippleColor = Color.parseColor(isDark ? "#262DD4BF" : "#1A0D9488");

        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        dialog.setOnShowListener(d -> {
            View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                sheet.setBackgroundColor(Color.TRANSPARENT);
            }
        });

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(surfaceColor);
        float r = dp(activity, 20);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        bg.setStroke(dp(activity, 1), borderColor);
        root.setBackground(bg);

        int baseBottomPad = dp(activity, 18);
        root.setPadding(0, dp(activity, 10), 0, baseBottomPad);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(0, dp(activity, 10), 0, baseBottomPad + bars.bottom);
            return insets;
        });

        // Drag handle
        View handle = new View(activity);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(handleColor);
        handleBg.setCornerRadius(dp(activity, 2));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(activity, 14);
        root.addView(handle, hLp);

        // Header
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(activity, 20), 0, dp(activity, 20), dp(activity, 10));

        TextView titleTv = new TextView(activity);
        titleTv.setText(title);
        titleTv.setTextSize(16f);
        titleTv.setTypeface(null, Typeface.BOLD);
        titleTv.setTextColor(titleColor);
        header.addView(titleTv);

        if (subtitle != null && !subtitle.trim().isEmpty()) {
            TextView subTv = new TextView(activity);
            subTv.setText(subtitle);
            subTv.setTextSize(12.5f);
            subTv.setTextColor(subColor);
            subTv.setPadding(0, dp(activity, 4), 0, 0);
            header.addView(subTv);
        }
        root.addView(header);

        // Divider
        View div = new View(activity);
        div.setBackgroundColor(borderColor);
        root.addView(div, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 1)));

        // Scrollable rows
        ScrollView scroll = new ScrollView(activity);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 10), dp(activity, 4));

        for (int i = 0; i < items.size(); i++) {
            final int index = i;
            SheetItem item = items.get(i);

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(activity, 52));
            row.setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10));

            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setColor(item.selected ? selectedBgColor : Color.TRANSPARENT);
            rowBg.setCornerRadius(dp(activity, 12));
            RippleDrawable ripple = new RippleDrawable(ColorStateList.valueOf(rippleColor), rowBg, rowBg);
            row.setBackground(ripple);
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> {
                dialog.dismiss();
                if (listener != null) listener.onSelected(index);
            });

            LinearLayout textCol = new LinearLayout(activity);
            textCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(textCol, tcLp);

            TextView rowTitle = new TextView(activity);
            rowTitle.setText(item.title);
            rowTitle.setTextSize(14.5f);
            rowTitle.setTypeface(null, item.selected ? Typeface.BOLD : Typeface.NORMAL);
            rowTitle.setTextColor(item.selected ? selectedColor : itemTextColor);
            textCol.addView(rowTitle);

            if (!item.meta.isEmpty()) {
                TextView rowMeta = new TextView(activity);
                rowMeta.setText(item.meta);
                rowMeta.setTextSize(12f);
                rowMeta.setTextColor(subColor);
                rowMeta.setPadding(0, dp(activity, 2), 0, 0);
                textCol.addView(rowMeta);
            }

            if (item.selected) {
                ImageView check = new ImageView(activity);
                check.setImageResource(R.drawable.ic_player_check);
                check.setColorFilter(selectedColor);
                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(activity, 20), dp(activity, 20));
                cLp.setMarginStart(dp(activity, 10));
                row.addView(check, cLp);
            }

            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            );
            rLp.bottomMargin = dp(activity, 2);
            list.addView(row, rLp);
        }

        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        dialog.setContentView(root);
        dialog.show();
    }
}
