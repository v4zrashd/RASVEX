package com.rashd.rasvex;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity implements AgentEngine.Listener, ToolExecutor.Confirmer {

    private Prefs prefs;
    private AgentEngine engine;
    private ChatAdapter adapter;

    private ListView chatList;
    private EditText input;
    private ImageButton sendButton;
    private ImageButton settingsButton;
    private ImageButton newChatButton;
    private TextView statusBadge;
    private TextView rootBadge;
    private TextView modelText;

    private boolean running = false;
    private boolean rootAvailable = false;
    private boolean rootChecked = false;
    private int pendingToolPos = -1;

    // Typewriter animation state
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ChatItem typingItem;
    private String typingFull = "";
    private Runnable typingRunnable;

    // Animated "typing…" placeholder bubble shown while waiting for the model
    private ChatItem placeholderItem;
    private Runnable placeholderRunnable;
    private int placeholderPhase = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = new Prefs(this);
        engine = new AgentEngine(getApplicationContext(), prefs, this, this);
        adapter = new ChatAdapter(this);

        chatList = (ListView) findViewById(R.id.chatList);
        input = (EditText) findViewById(R.id.input);
        sendButton = (ImageButton) findViewById(R.id.sendButton);
        settingsButton = (ImageButton) findViewById(R.id.settingsButton);
        newChatButton = (ImageButton) findViewById(R.id.newChatButton);
        statusBadge = (TextView) findViewById(R.id.statusBadge);
        rootBadge = (TextView) findViewById(R.id.rootBadge);
        modelText = (TextView) findViewById(R.id.modelText);

        chatList.setAdapter(adapter);

        sendButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (running) {
                    engine.cancel();
                } else {
                    sendCurrentInput();
                }
            }
        });

        settingsButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSettings();
            }
        });

        newChatButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startNewChat();
            }
        });

        addWelcome();
        refreshHeader();
        checkRootAsync();
    }

    private void checkRootAsync() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final RootShell.RootStatus status = RootShell.checkRoot();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        rootChecked = true;
                        rootAvailable = status.available;
                        refreshHeader();
                    }
                });
            }
        }, "rasvex-root-check").start();
    }

    private void addWelcome() {
        adapter.add(new ChatItem(ChatItem.TYPE_ASSISTANT, getString(R.string.welcome), null, null));
    }

    private void sendCurrentInput() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        if (!prefs.isConfigured()) {
            adapter.add(new ChatItem(ChatItem.TYPE_ERROR,
                    "No API key configured. Tap the settings icon at the top right, paste your API key and pick a model first.", null, null));
        } else {
            finishTyping();
            input.setText("");
            adapter.add(new ChatItem(ChatItem.TYPE_USER, text, null, null));
            scrollToBottom();
            pendingToolPos = -1;
            engine.send(text);
            return;
        }
        scrollToBottom();
        openSettings();
    }

    private void openSettings() {
        SettingsDialog.show(this, prefs, new Runnable() {
            @Override
            public void run() {
                refreshHeader();
                Toast.makeText(MainActivity.this, "Settings saved", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void startNewChat() {
        if (running) engine.cancel();
        hidePlaceholder();
        finishTyping();
        engine.clearHistory();
        adapter.clear();
        pendingToolPos = -1;
        addWelcome();
        scrollToBottom();
    }

    private void refreshHeader() {
        boolean configured = prefs.isConfigured();

        if (running) {
            statusBadge.setText("● WORKING");
            statusBadge.setTextColor(getColor(R.color.rasvex_red_soft));
            statusBadge.setBackgroundResource(R.drawable.bg_pill_red);
        } else if (configured) {
            statusBadge.setText("● READY");
            statusBadge.setTextColor(getColor(R.color.rasvex_red_soft));
            statusBadge.setBackgroundResource(R.drawable.bg_pill_red);
        } else {
            statusBadge.setText("● SETUP");
            statusBadge.setTextColor(getColor(R.color.rasvex_muted));
            statusBadge.setBackgroundResource(R.drawable.bg_pill);
        }

        if (!rootChecked) {
            rootBadge.setText("ROOT …");
            rootBadge.setTextColor(getColor(R.color.rasvex_muted));
        } else if (rootAvailable && prefs.isRootEnabled()) {
            rootBadge.setText("ROOT ✓");
            rootBadge.setTextColor(getColor(R.color.rasvex_green));
        } else if (rootAvailable) {
            rootBadge.setText("ROOT OFF");
            rootBadge.setTextColor(getColor(R.color.rasvex_muted));
        } else {
            rootBadge.setText("NO ROOT");
            rootBadge.setTextColor(getColor(R.color.rasvex_muted));
        }

        if (configured) {
            String host = null;
            try {
                host = Uri.parse(prefs.getBaseUrl()).getHost();
            } catch (Exception ignored) { }
            String label = prefs.getProvider().toUpperCase(Locale.US) + "  ·  " + prefs.getModel();
            if (host != null && !host.isEmpty()) label += "  ·  " + host;
            modelText.setText(label);
            modelText.setTextColor(getColor(R.color.rasvex_muted));
        } else {
            modelText.setText("No API key — open settings to connect a model");
            modelText.setTextColor(getColor(R.color.rasvex_red_soft));
        }
    }

    private void scrollToBottom() {
        chatList.post(new Runnable() {
            @Override
            public void run() {
                adapter.scrollToBottom(chatList);
            }
        });
    }

    // -----------------------------------------------------------------
    // AgentEngine.Listener (always called on the main thread)
    // -----------------------------------------------------------------

    @Override
    public void onToolStart(String name, String summary) {
        hidePlaceholder();
        finishTyping();
        pendingToolPos = adapter.add(new ChatItem(ChatItem.TYPE_TOOL, "Running…",
                name.toUpperCase(Locale.US) + "  ›  " + summary, "Running…"));
        scrollToBottom();
    }

    @Override
    public void onToolResult(String name, String summary, String result) {
        String title = name.toUpperCase(Locale.US) + "  ›  " + summary;
        String preview = result == null ? "" : result;
        if (preview.length() > 420) preview = preview.substring(0, 420) + "…";
        if (preview.trim().isEmpty()) preview = "(no output)";
        if (pendingToolPos >= 0 && pendingToolPos < adapter.getCount()) {
            adapter.updateTool(pendingToolPos, title, preview, result);
        } else {
            adapter.add(new ChatItem(ChatItem.TYPE_TOOL, preview, title, result));
        }
        pendingToolPos = -1;
        scrollToBottom();
        // The agent will call the model again after the tool result; show the typing dots.
        showPlaceholder();
    }

    @Override
    public void onAssistantMessage(String text) {
        hidePlaceholder();
        finishTyping();
        final String full = text == null ? "" : text;
        final ChatItem item = new ChatItem(ChatItem.TYPE_ASSISTANT, "", null, full);
        typingItem = item;
        typingFull = full;
        adapter.add(item);
        scrollToBottom();
        startTyping();
    }

    @Override
    public void onNotice(String message) {
        adapter.add(new ChatItem(ChatItem.TYPE_TOOL, message, "NOTICE", message));
        scrollToBottom();
    }

    @Override
    public void onError(String message) {
        hidePlaceholder();
        finishTyping();
        if (pendingToolPos >= 0 && pendingToolPos < adapter.getCount()) {
            pendingToolPos = -1;
        }
        adapter.add(new ChatItem(ChatItem.TYPE_ERROR, message, null, null));
        scrollToBottom();
    }

    @Override
    public void onStateChanged(boolean running) {
        this.running = running;
        if (running) {
            sendButton.setBackgroundResource(R.drawable.bg_send_stop);
            sendButton.setImageResource(R.drawable.ic_stop);
            sendButton.setContentDescription("Stop");
            showPlaceholder();
        } else {
            sendButton.setBackgroundResource(R.drawable.bg_send);
            sendButton.setImageResource(R.drawable.ic_send);
            sendButton.setContentDescription("Send");
            hidePlaceholder();
        }
        refreshHeader();
    }

    // -----------------------------------------------------------------
    // Typing animations
    // -----------------------------------------------------------------

    private void startTyping() {
        final ChatItem item = typingItem;
        final String full = typingFull;
        if (item == null) return;
        final int total = full.codePointCount(0, full.length());
        if (total == 0) {
            finishTyping();
            return;
        }
        // ~42 chars/sec, clamped so short replies are still visible and long ones don't drag.
        final long duration = Math.min(6000L, Math.max(600L, total * 24L));
        final long startAt = SystemClock.uptimeMillis();
        typingRunnable = new Runnable() {
            @Override
            public void run() {
                if (typingItem != item) return;
                float f = (SystemClock.uptimeMillis() - startAt) / (float) duration;
                if (f > 1f) f = 1f;
                int count = Math.min(total, Math.max(1, Math.round(total * f)));
                int end = advanceOverMarks(full, full.offsetByCodePoints(0, count));
                boolean done = end >= full.length();
                String visible = full.substring(0, end);
                if (!done) visible = visible + "▍";
                adapter.updateText(item, visible);
                scrollToBottom();
                if (done) {
                    typingRunnable = null;
                    typingItem = null;
                    typingFull = "";
                } else {
                    ui.postDelayed(this, 16L);
                }
            }
        };
        ui.post(typingRunnable);
    }

    /** Keeps Bangla/Unicode combining marks attached to the character they modify. */
    private static int advanceOverMarks(String s, int end) {
        while (end < s.length()) {
            int cp = s.codePointAt(end);
            int type = Character.getType(cp);
            if (type == Character.NON_SPACING_MARK
                    || type == Character.COMBINING_SPACING_MARK
                    || type == Character.ENCLOSING_MARK) {
                end += Character.charCount(cp);
            } else {
                break;
            }
        }
        return end;
    }

    private void finishTyping() {
        if (typingRunnable != null) {
            ui.removeCallbacks(typingRunnable);
            typingRunnable = null;
        }
        if (typingItem != null) {
            adapter.updateText(typingItem, typingFull);
            typingItem = null;
        }
        typingFull = "";
    }

    private void showPlaceholder() {
        hidePlaceholder();
        placeholderPhase = 0;
        placeholderItem = new ChatItem(ChatItem.TYPE_TYPING, "●", null, null);
        adapter.add(placeholderItem);
        scrollToBottom();
        placeholderRunnable = new Runnable() {
            @Override
            public void run() {
                if (placeholderItem == null) return;
                placeholderPhase = (placeholderPhase + 1) % 4;
                String dots;
                if (placeholderPhase == 0) dots = "●";
                else if (placeholderPhase == 1) dots = "● ●";
                else if (placeholderPhase == 2) dots = "● ● ●";
                else dots = "● ●";
                adapter.updateText(placeholderItem, dots);
                placeholderRunnable = this;
                ui.postDelayed(this, 320L);
            }
        };
        ui.postDelayed(placeholderRunnable, 320L);
    }

    private void hidePlaceholder() {
        if (placeholderRunnable != null) {
            ui.removeCallbacks(placeholderRunnable);
            placeholderRunnable = null;
        }
        if (placeholderItem != null) {
            adapter.remove(placeholderItem);
            placeholderItem = null;
        }
    }

    // -----------------------------------------------------------------
    // ToolExecutor.Confirmer (called on the engine's background thread)
    // -----------------------------------------------------------------

    @Override
    public boolean confirm(final String title, final String detail) {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean allowed = new AtomicBoolean(false);
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) {
                    latch.countDown();
                    return;
                }
                try {
                    new AlertDialog.Builder(MainActivity.this, R.style.DialogTheme)
                            .setTitle(title)
                            .setMessage(detail)
                            .setPositiveButton("Allow", new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    allowed.set(true);
                                    latch.countDown();
                                }
                            })
                            .setNegativeButton("Deny", new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    latch.countDown();
                                }
                            })
                            .setOnCancelListener(new DialogInterface.OnCancelListener() {
                                @Override
                                public void onCancel(DialogInterface dialog) {
                                    latch.countDown();
                                }
                            })
                            .show();
                } catch (Exception e) {
                    latch.countDown();
                }
            }
        });
        try {
            if (!latch.await(180, TimeUnit.SECONDS)) return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return allowed.get();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        typingRunnable = null;
        placeholderRunnable = null;
        engine.shutdown();
        super.onDestroy();
    }
}
