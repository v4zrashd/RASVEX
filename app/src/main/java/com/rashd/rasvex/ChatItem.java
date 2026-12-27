package com.rashd.rasvex;

public class ChatItem {
    public static final int TYPE_USER = 0;
    public static final int TYPE_ASSISTANT = 1;
    public static final int TYPE_TOOL = 2;
    public static final int TYPE_ERROR = 3;
    public static final int TYPE_TYPING = 4;

    public final int type;
    public String title;
    public String text;
    public String fullText;

    public ChatItem(int type, String text, String title, String fullText) {
        this.type = type;
        this.text = text;
        this.title = title;
        this.fullText = fullText;
    }
}
