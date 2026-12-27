package com.cleanexplorer.filemanager.ui.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.model.AppEntry;
import com.cleanexplorer.filemanager.util.FileFormatUtils;

import java.util.ArrayList;
import java.util.List;

public class AppEntryAdapter extends BaseAdapter {

    static class ViewHolder {
        ImageView icon;
        TextView name;
        TextView details;
    }

    private final Context context;
    private final LayoutInflater inflater;
    private final List<AppEntry> items = new ArrayList<AppEntry>();
    private boolean darkTheme;

    public AppEntryAdapter(Context context) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
    }

    public void setDarkTheme(boolean darkTheme) {
        this.darkTheme = darkTheme;
    }

    public void setItems(List<AppEntry> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public AppEntry getItem(int position) {
        if (position < 0 || position >= items.size()) return null;
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_app_row, parent, false);
            holder = new ViewHolder();
            holder.icon = (ImageView) convertView.findViewById(R.id.app_icon);
            holder.name = (TextView) convertView.findViewById(R.id.app_name);
            holder.details = (TextView) convertView.findViewById(R.id.app_details);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        AppEntry entry = getItem(position);
        if (entry == null) return convertView;

        holder.name.setText(entry.appLabel);
        if (entry.icon != null) {
            holder.icon.setImageDrawable(entry.icon);
        } else {
            holder.icon.setImageResource(R.drawable.ic_file_apk);
        }
        String details = context.getString(R.string.app_version,
                entry.versionName == null ? "?" : entry.versionName, entry.versionCode)
                + "  •  " + FileFormatUtils.formatSize(entry.size);
        holder.details.setText(details);

        if (darkTheme) {
            holder.name.setTextColor(context.getResources().getColor(R.color.dark_text));
            holder.details.setTextColor(context.getResources().getColor(R.color.dark_text_secondary));
        } else {
            holder.name.setTextColor(context.getResources().getColor(R.color.light_text));
            holder.details.setTextColor(context.getResources().getColor(R.color.light_text_secondary));
        }
        return convertView;
    }
}
