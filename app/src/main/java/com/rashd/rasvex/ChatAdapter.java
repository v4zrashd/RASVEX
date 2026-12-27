package com.rashd.rasvex;

import android.app.AlertDialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class ChatAdapter extends BaseAdapter {

    private final LayoutInflater inflater;
    private final Context context;
    private final List<ChatItem> items = new ArrayList<>();

    public ChatAdapter(Context context) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public ChatItem getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 5;
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position).type;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        final ChatItem item = items.get(position);
        View v = convertView;
        if (v == null || !isRightType(v, item.type)) {
            v = inflateFor(item.type, parent);
        }
        switch (item.type) {
            case ChatItem.TYPE_USER: {
                TextView bubble = (TextView) v.findViewById(R.id.bubble);
                bubble.setText(item.text);
                break;
            }
            case ChatItem.TYPE_ASSISTANT:
            case ChatItem.TYPE_TYPING: {
                TextView bubble = (TextView) v.findViewById(R.id.bubble);
                bubble.setText(item.text);
                break;
            }
            case ChatItem.TYPE_TOOL: {
                TextView title = (TextView) v.findViewById(R.id.toolTitle);
                TextView body = (TextView) v.findViewById(R.id.toolBody);
                title.setText(item.title);
                body.setText(item.text);
                v.findViewById(R.id.toolCard).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        showFullToolResult(item);
                    }
                });
                break;
            }
            case ChatItem.TYPE_ERROR:
            default: {
                TextView error = (TextView) v.findViewById(R.id.errorText);
                error.setText(item.text);
                break;
            }
        }
        return v;
    }

    private boolean isRightType(View v, int type) {
        Object tag = v.getTag();
        return tag instanceof Integer && ((Integer) tag) == type;
    }

    private View inflateFor(int type, ViewGroup parent) {
        int layout;
        switch (type) {
            case ChatItem.TYPE_USER:
                layout = R.layout.item_message_user;
                break;
            case ChatItem.TYPE_ASSISTANT:
            case ChatItem.TYPE_TYPING:
                layout = R.layout.item_message_assistant;
                break;
            case ChatItem.TYPE_TOOL:
                layout = R.layout.item_message_tool;
                break;
            case ChatItem.TYPE_ERROR:
            default:
                layout = R.layout.item_message_error;
                break;
        }
        View v = inflater.inflate(layout, parent, false);
        v.setTag(type);
        return v;
    }

    private void showFullToolResult(ChatItem item) {
        String full = item.fullText == null ? item.text : item.fullText;
        AlertDialog dialog = new AlertDialog.Builder(context, R.style.DialogTheme)
                .setTitle(item.title)
                .setMessage(full)
                .setPositiveButton("Close", null)
                .create();
        dialog.show();
        TextView msg = dialog.findViewById(android.R.id.message);
        if (msg != null) {
            msg.setTextSize(12f);
            msg.setTypeface(android.graphics.Typeface.MONOSPACE);
            msg.setTextIsSelectable(true);
        }
    }

    public int add(ChatItem item) {
        items.add(item);
        notifyDataSetChanged();
        return items.size() - 1;
    }

    public void updateTool(int position, String title, String preview, String fullText) {
        if (position < 0 || position >= items.size()) return;
        ChatItem item = items.get(position);
        item.title = title;
        item.text = preview;
        item.fullText = fullText;
        notifyDataSetChanged();
    }

    public void updateText(ChatItem item, String text) {
        if (item == null) return;
        int idx = items.indexOf(item);
        if (idx < 0) return;
        item.text = text;
        notifyDataSetChanged();
    }

    public void remove(ChatItem item) {
        if (item == null) return;
        if (items.remove(item)) notifyDataSetChanged();
    }

    public void clear() {
        items.clear();
        notifyDataSetChanged();
    }

    public void scrollToBottom(ListView listView) {
        if (items.isEmpty()) return;
        listView.setSelection(items.size() - 1);
    }
}
