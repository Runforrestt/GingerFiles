package com.cleanexplorer.filemanager.ui.adapter;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.model.FileEntry;
import com.cleanexplorer.filemanager.core.prefs.AppPreferences;
import com.cleanexplorer.filemanager.core.task.ThumbnailLoadTask;
import com.cleanexplorer.filemanager.util.FileFormatUtils;
import com.cleanexplorer.filemanager.util.IconResolver;
import com.cleanexplorer.filemanager.util.ThumbnailCache;

import java.util.ArrayList;
import java.util.List;

public class FileEntryAdapter extends BaseAdapter {

    public interface SelectionProvider {
        boolean isSelectionMode();
        boolean isSelected(String path);
        void onItemChecked(String path, boolean checked);
    }

    static class ViewHolder {
        ImageView icon;
        TextView name;
        TextView details;
        CheckBox check;
        int viewMode;
    }

    private final Context context;
    private final LayoutInflater inflater;
    private final List<FileEntry> items = new ArrayList<FileEntry>();
    private final ThumbnailCache thumbnailCache;
    private int viewMode = AppPreferences.VIEW_LIST;
    private SelectionProvider selectionProvider;
    private boolean darkTheme = false;

    public FileEntryAdapter(Context context, ThumbnailCache thumbnailCache) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
        this.thumbnailCache = thumbnailCache;
    }

    public void setViewMode(int viewMode) {
        this.viewMode = viewMode;
        notifyDataSetChanged();
    }

    public int getViewMode() {
        return viewMode;
    }

    public void setSelectionProvider(SelectionProvider provider) {
        this.selectionProvider = provider;
    }

    public void setDarkTheme(boolean darkTheme) {
        this.darkTheme = darkTheme;
    }

    public void setItems(List<FileEntry> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    public List<FileEntry> getItems() {
        return items;
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public FileEntry getItem(int position) {
        if (position < 0 || position >= items.size()) return null;
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return viewMode == AppPreferences.VIEW_GRID ? 1 : 0;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        int layout = (viewMode == AppPreferences.VIEW_GRID) ? R.layout.item_file_grid : R.layout.item_file_row;
        if (convertView == null) {
            convertView = inflater.inflate(layout, parent, false);
            holder = new ViewHolder();
            holder.icon = (ImageView) convertView.findViewById(R.id.item_icon);
            holder.name = (TextView) convertView.findViewById(R.id.item_name);
            holder.details = (TextView) convertView.findViewById(R.id.item_details);
            holder.check = (CheckBox) convertView.findViewById(R.id.item_check);
            holder.viewMode = viewMode;
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
            // If recycled view is from other layout type, rebuild.
            if (holder == null || holder.icon == null || holder.name == null || holder.viewMode != viewMode) {
                convertView = inflater.inflate(layout, parent, false);
                holder = new ViewHolder();
                holder.icon = (ImageView) convertView.findViewById(R.id.item_icon);
                holder.name = (TextView) convertView.findViewById(R.id.item_name);
                holder.details = (TextView) convertView.findViewById(R.id.item_details);
                holder.check = (CheckBox) convertView.findViewById(R.id.item_check);
                holder.viewMode = viewMode;
                convertView.setTag(holder);
            }
        }

        final FileEntry entry = getItem(position);
        if (entry == null) return convertView;

        holder.name.setText(entry.name);
        bindDetails(holder, entry);
        bindIcon(holder, entry);
        bindSelection(holder, entry);
        applyThemeColors(holder);

        return convertView;
    }

    private void bindDetails(ViewHolder holder, FileEntry entry) {
        StringBuilder sb = new StringBuilder();
        sb.append(FileFormatUtils.formatDate(entry.lastModified));
        sb.append("  |  ");
        if (entry.isDirectory) {
            sb.append(context.getString(R.string.type_folder));
        } else {
            sb.append(FileFormatUtils.formatSize(entry.size));
        }
        holder.details.setText(sb.toString());
    }

    private void bindIcon(ViewHolder holder, FileEntry entry) {
        int iconRes = IconResolver.iconFor(entry);
        holder.icon.setTag(entry.path);
        holder.icon.setImageResource(iconRes);

        if (entry.isDirectory) return;

        boolean isImage = IconResolver.isImage(entry.extension);
        boolean isApk = IconResolver.isApk(entry.extension);
        if (!isImage && !isApk) return;

        String cacheKey = (isApk ? "apk:" : "img:") + entry.path;
        Bitmap cached = thumbnailCache.get(cacheKey);
        if (cached != null && !cached.isRecycled()) {
            holder.icon.setImageBitmap(cached);
            return;
        }

        int size = context.getResources().getDimensionPixelSize(
                viewMode == AppPreferences.VIEW_GRID ? R.dimen.icon_size_grid : R.dimen.icon_size);
        // cap to avoid decoding huge bitmaps on low-RAM devices
        if (size <= 0 || size > 96) size = 72;
        int type = isApk ? ThumbnailLoadTask.TYPE_APK : ThumbnailLoadTask.TYPE_IMAGE;
        // Use AsyncTask.execute() (serial on API 11+, but this project targets 10; safe and simple)
        new ThumbnailLoadTask(context, type, entry.path, size, thumbnailCache, holder.icon, entry.path).execute();
    }

    private void bindSelection(ViewHolder holder, final FileEntry entry) {
        final boolean selectionMode = selectionProvider != null && selectionProvider.isSelectionMode();
        if (holder.check != null) {
            holder.check.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
            holder.check.setOnCheckedChangeListener(null);
            boolean checked = selectionMode && selectionProvider != null && selectionProvider.isSelected(entry.path);
            holder.check.setChecked(checked);
            if (selectionMode) {
                holder.check.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (selectionProvider != null) {
                            boolean nowChecked = ((CheckBox) v).isChecked();
                            selectionProvider.onItemChecked(entry.path, nowChecked);
                        }
                    }
                });
            } else {
                holder.check.setOnClickListener(null);
            }
        }
    }

    private void applyThemeColors(ViewHolder holder) {
        if (darkTheme) {
            holder.name.setTextColor(context.getResources().getColor(R.color.dark_text));
            holder.details.setTextColor(context.getResources().getColor(R.color.dark_text_secondary));
        } else {
            holder.name.setTextColor(context.getResources().getColor(R.color.light_text));
            holder.details.setTextColor(context.getResources().getColor(R.color.light_text_secondary));
        }
    }
}
