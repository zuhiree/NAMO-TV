package com.namo.tv.launcher;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Starting apps. */
final class Launch {
    private Launch() {}

    static boolean open(Activity act, AppRepo repo, AppEntry a, View from) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(a.leanback ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER);
        i.setComponent(a.comp);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        Bundle opts = null;
        if (from != null && from.getWidth() > 0) {
            opts = ActivityOptions.makeScaleUpAnimation(from, 0, 0, from.getWidth(), from.getHeight()).toBundle();
        }
        try {
            act.startActivity(i, opts);
            repo.recordLaunch(a.pkg);
            return true;
        } catch (Exception e) {
            // fall back to the package's default launch intent
            try {
                Intent li = act.getPackageManager().getLeanbackLaunchIntentForPackage(a.pkg);
                if (li == null) li = act.getPackageManager().getLaunchIntentForPackage(a.pkg);
                if (li != null) {
                    li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    act.startActivity(li);
                    repo.recordLaunch(a.pkg);
                    return true;
                }
            } catch (Exception ignored) { }
            Toast.makeText(act, "Couldn't open " + a.label, Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    /** Opens the first system settings screen that exists on this firmware. */
    static void system(Activity act, String... actions) {
        for (String a : actions) {
            try {
                act.startActivity(new Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (Exception ignored) { }
        }
        Toast.makeText(act, "That settings screen isn't available on this box", Toast.LENGTH_SHORT).show();
    }
}

/** Glass dialogs: app options, category picker, search, text prompt. */
final class Dialogs {
    private Dialogs() {}

    static Dialog base(Activity act, int widthDp) {
        Dialog d = new Dialog(act, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setDimAmount(0.65f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        return d;
    }

    static LinearLayout panel(Activity act) {
        LinearLayout p = new LinearLayout(act);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackground(Ui.glass(26, Ui.PANEL, 0x33FFFFFF));
        int pad = Ui.dp(26);
        p.setPadding(pad, pad, pad, pad);
        p.setClipChildren(false);
        p.setClipToPadding(false);
        return p;
    }

    static Pill item(Activity act, String icon, String text) {
        Pill p = new Pill(act, icon, text, false).radius(14).focusScale(1.03f);
        p.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        return p;
    }

    private static void add(LinearLayout list, Pill p) {
        list.addView(p, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, Ui.dp(8)));
    }

    // ------------------------------------------------------------------ app options

    static Dialog appOptions(final Activity act, final AppRepo repo, final AppEntry a, final Runnable changed) {
        final Dialog d = base(act, 460);
        LinearLayout p = panel(act);
        LinearLayout head = new LinearLayout(act);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView iv = new ImageView(act);
        iv.setImageDrawable(a.icon);
        head.addView(iv, Ui.lp(Ui.dp(44), Ui.dp(44)));
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(act, a.label, 20, Ui.TEXT, Ui.bold));
        col.addView(Ui.text(act, a.pkg, 12, Ui.TEXT_MUTED, Ui.regular), Ui.lp(Ui.WRAP, Ui.WRAP, 0, Ui.dp(4), 0, 0));
        head.addView(col, Ui.lp(0, Ui.WRAP, Ui.dp(14), 0, 0, 0));
        ((LinearLayout.LayoutParams) col.getLayoutParams()).weight = 1;
        p.addView(head, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, Ui.dp(18)));
        final LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        p.addView(list);
        mainList(act, repo, a, changed, d, list);
        d.setContentView(p, new ViewGroup.LayoutParams(Ui.dp(460), Ui.WRAP));
        d.show();
        return d;
    }

    private static void mainList(final Activity act, final AppRepo repo, final AppEntry a, final Runnable changed,
                                 final Dialog d, final LinearLayout list) {
        list.removeAllViews();
        Pill open = item(act, "play", "Open");
        open.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); Launch.open(act, repo, a, null); }
        });
        add(list, open);
        final boolean fav = repo.isFav(a.pkg);
        Pill favP = item(act, fav ? "star_fill" : "star", fav ? "Remove from Favorites" : "Add to Favorites");
        favP.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { repo.toggleFav(a.pkg); d.dismiss(); changed.run(); }
        });
        add(list, favP);
        if (fav) {
            Pill front = item(act, "chevron", "Move to front of Favorites");
            front.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { repo.moveFavFront(a.pkg); d.dismiss(); changed.run(); }
            });
            add(list, front);
        }
        Pill cat = item(act, "folder", "Move to category…  (" + AppRepo.title(repo.category(a)) + ")");
        cat.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { categoryList(act, repo, a, changed, d, list); }
        });
        add(list, cat);
        final boolean isHidden = repo.hidden().contains(a.pkg);
        Pill hide = item(act, isHidden ? "check" : "eye_off", isHidden ? "Show on home screen" : "Hide from home screen");
        hide.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                repo.setHidden(a.pkg, !isHidden);
                d.dismiss();
                changed.run();
                if (!isHidden) Toast.makeText(act, a.label + " hidden. Show it again in Settings Center › Applications.", Toast.LENGTH_LONG).show();
            }
        });
        add(list, hide);
        Pill info = item(act, "info", "App info");
        info.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                d.dismiss();
                try {
                    act.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    Toast.makeText(act, "App info isn't available on this box", Toast.LENGTH_SHORT).show();
                }
            }
        });
        add(list, info);
        if (!a.system) {
            Pill un = item(act, "trash", "Uninstall");
            un.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    d.dismiss();
                    try {
                        act.startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception e) {
                        Toast.makeText(act, "Uninstall screen isn't available", Toast.LENGTH_SHORT).show();
                    }
                }
            });
            add(list, un);
        }
        list.getChildAt(0).requestFocus();
    }

    private static void categoryList(final Activity act, final AppRepo repo, final AppEntry a, final Runnable changed,
                                     final Dialog d, final LinearLayout list) {
        list.removeAllViews();
        list.addView(Ui.text(act, "Choose a category", 14, Ui.TEXT_DIM, Ui.medium), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, Ui.dp(12)));
        String current = repo.category(a);
        boolean overridden = repo.sp.contains("cat:" + a.pkg);
        Pill auto = item(act, overridden ? "layout" : "check", "Automatic (" + AppRepo.title(a.autoCat) + ")");
        auto.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { repo.setCategory(a.pkg, null); d.dismiss(); changed.run(); }
        });
        add(list, auto);
        List<String> ids = new ArrayList<>(repo.customCategories());
        ids.addAll(Arrays.asList(AppRepo.BUILTIN));
        for (final String id : ids) {
            Pill p = item(act, overridden && id.equals(current) ? "check" : AppRepo.icon(id), AppRepo.title(id));
            p.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { repo.setCategory(a.pkg, id); d.dismiss(); changed.run(); }
            });
            add(list, p);
        }
        Pill back = item(act, "back", "Back");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { mainList(act, repo, a, changed, d, list); }
        });
        add(list, back);
        list.getChildAt(1).requestFocus();
    }

    // ------------------------------------------------------------------ text prompt

    interface TextResult { void onText(String s); }

    static Dialog prompt(final Activity act, String title, String hint, final TextResult result) {
        final Dialog d = base(act, 520);
        LinearLayout p = panel(act);
        p.addView(Ui.text(act, title, 20, Ui.TEXT, Ui.bold), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, Ui.dp(16)));
        final EditText et = field(act, hint);
        p.addView(et, Ui.lp(Ui.MATCH, Ui.WRAP));
        LinearLayout row = new LinearLayout(act);
        row.setGravity(Gravity.END);
        Pill cancel = new Pill(act, null, "Cancel", false);
        Pill ok = new Pill(act, "check", "Save", true);
        row.addView(cancel);
        row.addView(ok, Ui.lp(Ui.WRAP, Ui.WRAP, Ui.dp(12), 0, 0, 0));
        p.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(18), 0, 0));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); result.onText(et.getText().toString()); }
        });
        et.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent e) {
                d.dismiss();
                result.onText(et.getText().toString());
                return true;
            }
        });
        d.setContentView(p, new ViewGroup.LayoutParams(Ui.dp(520), Ui.WRAP));
        d.show();
        et.requestFocus();
        return d;
    }

    static EditText field(Activity act, String hint) {
        EditText et = new EditText(act);
        et.setHint(hint);
        et.setHintTextColor(Ui.TEXT_MUTED);
        et.setTextColor(Ui.TEXT);
        et.setTextSize(20);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        et.setBackground(Ui.glass(16, 0x26FFFFFF, 0x4DFFFFFF));
        et.setPadding(Ui.dp(18), Ui.dp(12), Ui.dp(18), Ui.dp(12));
        Ui.noDefaultHighlight(et);
        return et;
    }

    // ------------------------------------------------------------------ search

    static Dialog search(final Activity act, final AppRepo repo, final List<AppEntry> apps, String initial,
                         final int cardW, final int cardH, final Runnable changed) {
        final Dialog d = new Dialog(act, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen);
        Window w = d.getWindow();
        if (w != null) w.setBackgroundDrawable(new ColorDrawable(0xF20A0E19));
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.dp(48), Ui.dp(32), Ui.dp(48), 0);
        LinearLayout bar = new LinearLayout(act);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(new IconView(act, "search", Ui.TEXT, Ui.dp(28)));
        final EditText et = field(act, "Search your apps");
        et.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        bar.addView(et, Ui.lp(0, Ui.WRAP, Ui.dp(16), 0, 0, 0));
        ((LinearLayout.LayoutParams) et.getLayoutParams()).weight = 1;
        root.addView(bar, Ui.lp(Ui.MATCH, Ui.WRAP));
        final TextView count = Ui.text(act, "", 13, Ui.TEXT_MUTED, Ui.medium);
        root.addView(count, Ui.lp(Ui.WRAP, Ui.WRAP, Ui.dp(44), Ui.dp(14), 0, 0));
        ScrollView sv = new ScrollView(act);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        sv.setVerticalScrollBarEnabled(false);
        sv.setPadding(0, Ui.dp(16), 0, Ui.dp(40));
        final LinearLayout results = new LinearLayout(act);
        results.setOrientation(LinearLayout.VERTICAL);
        results.setClipChildren(false);
        sv.addView(results, new ViewGroup.LayoutParams(Ui.MATCH, Ui.WRAP));
        root.addView(sv, Ui.lp(Ui.MATCH, 0));
        ((LinearLayout.LayoutParams) sv.getLayoutParams()).weight = 1;
        final int gap = Ui.dp(22);
        final int cols = Math.max(1, (act.getResources().getDisplayMetrics().widthPixels - Ui.dp(96) + gap) / (cardW + gap));
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                String q = et.getText().toString().trim().toLowerCase(Locale.ROOT);
                results.removeAllViews();
                int n = 0;
                LinearLayout row = null;
                for (final AppEntry a : apps) {
                    if (q.length() > 0 && !a.label.toLowerCase(Locale.ROOT).contains(q) && !a.pkg.toLowerCase(Locale.ROOT).contains(q)) continue;
                    if (n % cols == 0) {
                        row = new LinearLayout(act);
                        row.setClipChildren(false);
                        results.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, Ui.dp(18)));
                    }
                    CardCell cell = new CardCell(act, a, "search", cardW, cardH, null);
                    cell.card.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) { d.dismiss(); Launch.open(act, repo, a, v); }
                    });
                    cell.card.setOnLongClickListener(new View.OnLongClickListener() {
                        @Override public boolean onLongClick(View v) { appOptions(act, repo, a, changed); return true; }
                    });
                    row.addView(cell, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, gap, 0));
                    n++;
                }
                count.setText(n == 0 ? "No apps match" : n + (n == 1 ? " app" : " apps"));
            }
        };
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { refresh.run(); }
        });
        et.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent e) {
                if (results.getChildCount() > 0) {
                    View first = ((ViewGroup) ((ViewGroup) results.getChildAt(0)).getChildAt(0));
                    ((CardCell) first).card.requestFocus();
                }
                return true;
            }
        });
        d.setContentView(root);
        if (initial != null && initial.length() > 0) {
            et.setText(initial);
            et.setSelection(initial.length());
        } else {
            refresh.run();
        }
        d.show();
        et.requestFocus();
        return d;
    }
}
