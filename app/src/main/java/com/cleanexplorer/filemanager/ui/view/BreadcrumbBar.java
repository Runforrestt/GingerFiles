package com.cleanexplorer.filemanager.ui.view;

import android.content.Context;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.ui.dialog.DialogFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class BreadcrumbBar {

    public interface OnPathClickListener {
        void onPathClicked(String path);
    }

    private final Context context;
    private final HorizontalScrollView scrollView;
    private final LinearLayout container;
    private final OnPathClickListener listener;
    private boolean darkTheme;

    public BreadcrumbBar(Context context, HorizontalScrollView scrollView, LinearLayout container,
                         OnPathClickListener listener) {
        this.context = context;
        this.scrollView = scrollView;
        this.container = container;
        this.listener = listener;
    }

    public void setDarkTheme(boolean darkTheme) {
        this.darkTheme = darkTheme;
    }

    public void setPath(String path) {
        container.removeAllViews();
        if (path == null || path.length() == 0) {
            path = "/";
        }

        final List<String> segments = buildSegments(path);
        // Render as a single path line like /mnt/sdcard/Download with current folder highlighted.
        StringBuilder prefix = new StringBuilder();
        for (int i = 0; i < segments.size(); i++) {
            final String segPath = segments.get(i);
            final boolean last = (i == segments.size() - 1);
            String label = labelFor(segPath);
            if ("/".equals(segPath)) {
                prefix.append("/");
                // show root slash as clickable
                appendSegment("/", segPath, false);
                continue;
            }
            // add separator slash before non-root when previous wasn't just root
            if (i > 1) {
                appendPlain("/");
            } else if (i == 1) {
                // after root, no extra slash needed because root already shows /
            }
            appendSegment(label, segPath, last);
            if (!last) {
                appendPlain("/");
            }
        }

        // Scroll to end so current folder is visible.
        scrollView.post(new Runnable() {
            @Override
            public void run() {
                scrollView.fullScroll(HorizontalScrollView.FOCUS_RIGHT);
            }
        });
    }

    private void appendPlain(String text) {
        TextView sep = new TextView(context);
        sep.setText(text);
        sep.setTextSize(14);
        sep.setPadding(0, dp(2), 0, dp(2));
        sep.setTextColor(context.getResources().getColor(R.color.gb_text_dim2));
        container.addView(sep);
    }

    private void appendSegment(String label, final String segPath, boolean last) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(14);
        tv.setSingleLine(true);
        tv.setPadding(dp(1), dp(2), dp(1), dp(2));
        if (last) {
            tv.setTextColor(context.getResources().getColor(R.color.gb_text));
        } else {
            tv.setTextColor(context.getResources().getColor(R.color.gb_text_dim2));
        }
        tv.setBackgroundResource(R.drawable.list_selector_gb);
        tv.setClickable(true);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onPathClicked(segPath);
                }
            }
        });
        container.addView(tv);
    }

    private List<String> buildSegments(String path) {
        ArrayList<String> result = new ArrayList<String>();
        File f = new File(path);
        String abs = f.getAbsolutePath();
        if (abs == null || abs.length() == 0) abs = "/";

        if ("/".equals(abs)) {
            result.add("/");
            return result;
        }

        ArrayList<String> parts = new ArrayList<String>();
        File cur = new File(abs);
        while (cur != null) {
            parts.add(cur.getAbsolutePath());
            String parent = cur.getParent();
            if (parent == null || parent.equals(cur.getAbsolutePath())) {
                break;
            }
            cur = new File(parent);
        }

        for (int i = parts.size() - 1; i >= 0; i--) {
            result.add(parts.get(i));
        }

        if (result.isEmpty() || !"/".equals(result.get(0))) {
            result.add(0, "/");
        }
        return result;
    }

    private String labelFor(String segPath) {
        if ("/".equals(segPath)) {
            return "/";
        }
        File f = new File(segPath);
        String name = f.getName();
        if (name == null || name.length() == 0) {
            return segPath;
        }
        return name;
    }

    private int dp(int value) {
        return DialogFactory.dp(context, value);
    }
}
