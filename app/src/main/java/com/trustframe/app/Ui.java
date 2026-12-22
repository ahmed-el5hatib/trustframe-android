package com.trustframe.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The design tokens and the shared components, in one place so every screen uses the same
 * spacing, type and colour. Values are taken from the desktop stylesheet so the phone reads
 * as the same product: light surfaces, hairline borders, navy as the single accent, and the
 * semantic red / green / amber reserved for evidence.
 */
final class Ui {

    // Colour tokens
    static final int BG = Color.parseColor("#f6f6f8");
    static final int PANEL = Color.parseColor("#ffffff");
    static final int LINE = Color.parseColor("#e4e4ea");
    static final int INK = Color.parseColor("#16161a");
    static final int INK2 = Color.parseColor("#3a3a42");
    static final int MUTED = Color.parseColor("#6b6b75");
    static final int NAVY = Color.parseColor("#1f3a5f");
    static final int NAVY_DARK = Color.parseColor("#19314f");
    static final int RED = Color.parseColor("#a31621");
    static final int GREEN = Color.parseColor("#1b5e20");
    static final int AMBER = Color.parseColor("#8a6d00");
    static final int SOFT = Color.parseColor("#fbfbfd");
    static final int SELECTED = Color.parseColor("#eef2f8");
    static final int CHIP_RED_BG = Color.parseColor("#fbe9ea");
    static final int CHIP_RED_LINE = Color.parseColor("#f0c9cd");
    static final int CHIP_GREEN_BG = Color.parseColor("#eaf3eb");
    static final int CHIP_GREEN_LINE = Color.parseColor("#c9e0cb");
    static final int CHIP_GREY_BG = Color.parseColor("#f2f2f5");
    static final int CHIP_GREY_LINE = Color.parseColor("#e0e0e6");
    static final int SCRIM = Color.parseColor("#66000000");

    // Spacing scale, 4dp base
    static final int S1 = 4;
    static final int S2 = 8;
    static final int S3 = 12;
    static final int S4 = 16;
    static final int S6 = 24;
    static final int S8 = 32;

    // Type scale
    static final int CAPTION = 11;
    static final int SECONDARY = 12;
    static final int BODY = 14;
    static final int TITLE = 17;
    static final int DISPLAY = 26;
    static final int NUMERAL = 34;

    // Radii and metrics
    static final int R_CONTROL = 8;
    static final int R_CARD = 12;
    static final int TOUCH = 48;
    static final int ROW = 52;

    private final Activity activity;
    final float density;

    Ui(Activity activity) {
        this.activity = activity;
        this.density = activity.getResources().getDisplayMetrics().density;
    }

    int dp(int value) {
        return Math.round(value * density);
    }

    // ---------------------------------------------------------------- surfaces

    GradientDrawable surface(int color, int radius, int strokeColor, int strokeWidth) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (strokeWidth > 0) {
            shape.setStroke(dp(strokeWidth), strokeColor);
        }
        return shape;
    }

    LinearLayout card() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(surface(PANEL, R_CARD, LINE, 1));
        card.setPadding(dp(S4), dp(S4), dp(S4), dp(S4));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, dp(S3), 0, 0);
        card.setLayoutParams(params);
        return card;
    }

    LinearLayout softCard() {
        LinearLayout card = card();
        card.setBackground(surface(SOFT, R_CARD, LINE, 1));
        return card;
    }

    View divider() {
        View line = new View(activity);
        line.setBackgroundColor(LINE);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        params.setMargins(0, dp(S3), 0, dp(S3));
        line.setLayoutParams(params);
        return line;
    }

    // ---------------------------------------------------------------- type

    TextView text(String value, int sizeSp, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(sizeSp);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        view.setGravity(Gravity.START);
        return view;
    }

    TextView caption(String value) {
        TextView view = text(value.toUpperCase(), CAPTION, MUTED, false);
        view.setLetterSpacing(0.06f);
        return view;
    }

    TextView sectionTitle(String value) {
        return text(value, BODY, INK, true);
    }

    // ---------------------------------------------------------------- controls

    TextView button(String label, boolean primary) {
        TextView view = text(label, BODY, primary ? Color.WHITE : INK2, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(S3), 0, dp(S3), 0);
        view.setBackground(primary
                ? surface(NAVY, R_CONTROL, 0, 0)
                : surface(PANEL, R_CONTROL, LINE, 1));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        view.setLayoutParams(params);
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    TextView destructiveButton(String label) {
        TextView view = text(label, BODY, RED, true);
        view.setGravity(Gravity.CENTER);
        view.setBackground(surface(PANEL, R_CONTROL, Color.parseColor("#e8c4c7"), 1));
        view.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        view.setClickable(true);
        return view;
    }

    void disable(TextView button, boolean disabled) {
        button.setAlpha(disabled ? 0.4f : 1f);
        button.setClickable(!disabled);
    }

    ImageView icon(int drawableId, int color, int sizeDp) {
        ImageView view = new ImageView(activity);
        view.setImageResource(drawableId);
        view.setColorFilter(color);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp));
        view.setLayoutParams(params);
        return view;
    }

    // ---------------------------------------------------------------- small parts

    TextView chip(String label, int bg, int line, int textColor) {
        TextView chip = text(label.toUpperCase(), CAPTION, textColor, true);
        chip.setLetterSpacing(0.04f);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(S2), dp(S1), dp(S2), dp(S1));
        chip.setBackground(surface(bg, 999, line, 1));
        return chip;
    }

    LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    LinearLayout.LayoutParams fill() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    LinearLayout.LayoutParams weight(float value) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, value);
    }

    LinearLayout horizontal() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    LinearLayout vertical() {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    void gap(View view, int topDp) {
        view.setPadding(view.getPaddingLeft(), dp(topDp), view.getPaddingRight(),
                view.getPaddingBottom());
    }
}
