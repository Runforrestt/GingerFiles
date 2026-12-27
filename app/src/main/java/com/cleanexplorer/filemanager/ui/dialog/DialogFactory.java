package com.cleanexplorer.filemanager.ui.dialog;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.cleanexplorer.filemanager.R;

public final class DialogFactory {
    private DialogFactory() {
    }

    public interface TextCallback {
        void onText(String text);
    }

    public static void showMessage(Context context, String title, String message) {
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    public static void showError(Context context, String message) {
        showMessage(context, context.getString(R.string.error), message);
    }

    public static void showConfirm(Context context, String title, String message,
                                   DialogInterface.OnClickListener onYes) {
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(R.string.yes, onYes)
                .setNegativeButton(R.string.no, null)
                .show();
    }

    public static void showTextInput(Context context, String title, String initialValue,
                                     String hint, final TextCallback callback) {
        final EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        if (hint != null) input.setHint(hint);
        if (initialValue != null) {
            input.setText(initialValue);
            input.setSelection(input.getText().length());
        }
        int pad = dp(context, 16);
        LinearLayout container = new LinearLayout(context);
        container.setPadding(pad, dp(context, 8), pad, 0);
        container.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(context)
                .setTitle(title)
                .setView(container)
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (callback != null) {
                            callback.onText(input.getText().toString());
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    public static void toast(Context context, int msgRes) {
        Toast.makeText(context, msgRes, Toast.LENGTH_SHORT).show();
    }

    public static void toast(Context context, String msg) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
    }

    public static int dp(Context context, int dp) {
        float density = context.getResources().getDisplayMetrics().density;
        return (int) (dp * density + 0.5f);
    }

    public static TextView makeSimpleRowText(Context context) {
        TextView tv = new TextView(context);
        int p = dp(context, 12);
        tv.setPadding(p, p, p, p);
        tv.setTextSize(16);
        return tv;
    }
}
