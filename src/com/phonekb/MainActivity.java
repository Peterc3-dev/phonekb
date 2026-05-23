package com.phonekb;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

public class MainActivity extends Activity {

    private static final String HIDG = "/dev/hidg0";
    private FileOutputStream hidFd;
    private boolean hidReady = false;
    private TextView statusView;
    private Handler handler = new Handler(Looper.getMainLooper());

    private boolean modCtrl, modAlt, modShift, modGui;
    private float lastTouchX, lastTouchY;
    private long touchStartTime;
    private boolean trackpadActive;
    private static final float SENSITIVITY = 2.0f;

    private boolean trackpadOnLeft = true;
    private LinearLayout rootLayout;
    private LinearLayout trackpadPanel;
    private LinearLayout keyboardPanel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUI();

        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.HORIZONTAL);
        rootLayout.setBackgroundColor(0xFF0A0A0A);

        trackpadPanel = buildTrackpadPanel();
        keyboardPanel = buildKeyboardPanel();

        applyLayout();
        setContentView(rootLayout);

        new Thread(this::setupHid).start();
    }

    private void applyLayout() {
        rootLayout.removeAllViews();
        LinearLayout.LayoutParams tpParams = new LinearLayout.LayoutParams(0, LP_MATCH, 3.5f);
        LinearLayout.LayoutParams kbParams = new LinearLayout.LayoutParams(0, LP_MATCH, 6.5f);

        if (trackpadOnLeft) {
            rootLayout.addView(trackpadPanel, tpParams);
            rootLayout.addView(keyboardPanel, kbParams);
        } else {
            rootLayout.addView(keyboardPanel, kbParams);
            rootLayout.addView(trackpadPanel, tpParams);
        }
    }

    private void swapSides() {
        trackpadOnLeft = !trackpadOnLeft;
        applyLayout();
    }

    // ---- Trackpad Panel ----

    private LinearLayout buildTrackpadPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(0xFF0A0A0A);

        // Swap button
        Button swap = makeBtn("⇄", 14);
        swap.setBackgroundColor(0xFF0A0A0A);
        swap.setOnClickListener(v -> swapSides());
        panel.addView(swap, lp(LP_MATCH, dp(28)));

        // Trackpad area
        FrameLayout tp = new FrameLayout(this);
        tp.setBackgroundColor(0xFF111111);
        TextView label = new TextView(this);
        label.setText("TRACKPAD");
        label.setTextColor(0xFF1A1A1A);
        label.setTextSize(14);
        label.setGravity(Gravity.CENTER);
        tp.addView(label, new FrameLayout.LayoutParams(LP_MATCH, LP_MATCH));

        tp.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastTouchX = e.getX(); lastTouchY = e.getY();
                    touchStartTime = System.currentTimeMillis();
                    trackpadActive = true;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (trackpadActive && e.getPointerCount() == 1) {
                        float dx = (e.getX() - lastTouchX) * SENSITIVITY;
                        float dy = (e.getY() - lastTouchY) * SENSITIVITY;
                        lastTouchX = e.getX(); lastTouchY = e.getY();
                        sendMouse(0, (int) dx, (int) dy, 0);
                    } else if (e.getPointerCount() == 2) {
                        float midY = (e.getY(0) + e.getY(1)) / 2;
                        float scrollDy = midY - lastTouchY;
                        lastTouchY = midY;
                        if (Math.abs(scrollDy) > 3)
                            sendMouse(0, 0, 0, -(int)(scrollDy / 8));
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (trackpadActive && System.currentTimeMillis() - touchStartTime < 200)
                        sendClick(1);
                    trackpadActive = false;
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (e.getPointerCount() == 2)
                        lastTouchY = (e.getY(0) + e.getY(1)) / 2;
                    break;
            }
            return true;
        });

        LinearLayout.LayoutParams tpLp = new LinearLayout.LayoutParams(LP_MATCH, 0, 1f);
        tpLp.setMargins(dp(2), dp(2), dp(2), dp(2));
        panel.addView(tp, tpLp);

        // Mouse buttons
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = {"L", "M", "R"};
        int[] codes = {1, 4, 2};
        for (int i = 0; i < 3; i++) {
            Button b = makeBtn(labels[i], 12);
            final int c = codes[i];
            b.setOnClickListener(v -> sendClick(c));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LP_MATCH, 1);
            p.setMargins(dp(1), dp(1), dp(1), dp(1));
            btns.addView(b, p);
        }
        panel.addView(btns, lp(LP_MATCH, dp(36)));

        return panel;
    }

    // ---- Keyboard Panel ----

    private LinearLayout buildKeyboardPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        // Status
        statusView = new TextView(this);
        statusView.setText("PhoneKB — initializing...");
        statusView.setTextColor(0xFF00FF00);
        statusView.setTypeface(Typeface.MONOSPACE);
        statusView.setTextSize(10);
        statusView.setPadding(dp(6), dp(2), dp(6), dp(2));
        statusView.setBackgroundColor(0xFF0A0A0A);
        panel.addView(statusView, lp(LP_MATCH, LP_WRAP));

        // Text input
        LinearLayout textRow = new LinearLayout(this);
        textRow.setOrientation(LinearLayout.HORIZONTAL);
        EditText input = new EditText(this);
        input.setHint("type text...");
        input.setHintTextColor(0xFF333333);
        input.setTextColor(0xFF00FF00);
        input.setBackgroundColor(0xFF111111);
        input.setTypeface(Typeface.MONOSPACE);
        input.setTextSize(12);
        input.setPadding(dp(6), dp(2), dp(2), dp(2));
        input.setId(android.R.id.text1);
        input.setSingleLine(true);
        textRow.addView(input, new LinearLayout.LayoutParams(0, LP_MATCH, 1));
        Button send = makeBtn("Send", 11);
        send.setOnClickListener(v -> {
            String t = input.getText().toString();
            if (!t.isEmpty()) { new Thread(() -> sendText(t)).start(); input.setText(""); }
        });
        textRow.addView(send, lp(dp(48), LP_MATCH));
        panel.addView(textRow, lp(LP_MATCH, dp(30)));

        // Ortholinear keyboard grid
        // Each row: uniform key width, no stagger
        String[][] keyLabels = {
            {"Esc","1","2","3","4","5","6","7","8","9","0","-","=","Bk"},
            {"Tab","Q","W","E","R","T","Y","U","I","O","P","[","]","\\"},
            {"Cap","A","S","D","F","G","H","J","K","L",";","'","Ent","Del"},
            {"Shf","Z","X","C","V","B","N","M",",",".","/","Up","Shf","Ins"},
            {"Ctrl","Gui","Alt","","","Space","","","Alt","Fn","Lt","Dn","Rt","Esc"},
        };
        int[][] keyCodes = {
            {41,30,31,32,33,34,35,36,37,38,39,45,46,42},
            {43,20,26,8,21,23,28,24,12,18,19,47,48,49},
            {57,4,22,7,9,10,11,13,14,15,51,52,40,76},
            {-1,29,27,6,25,5,17,16,54,55,56,82,-1,73},
            {-2,-4,-3,0,0,44,0,0,-3,-5,80,81,79,41},
        };

        boolean[] fnMode = {false};

        // F-key row (shown when Fn active, or always as top row)
        String[] fnLabels = {"F1","F2","F3","F4","F5","F6","F7","F8","F9","F10","F11","F12","Hm","End"};
        int[] fnCodes = {58,59,60,61,62,63,64,65,66,67,68,69,74,77};

        // F-key row (always visible, compact)
        LinearLayout fnRow = new LinearLayout(this);
        fnRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int j = 0; j < fnLabels.length; j++) {
            Button btn = makeBtn(fnLabels[j], 9);
            final int code = fnCodes[j];
            btn.setOnClickListener(v -> { sendKey(getModByte(), code); clearMods(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LP_MATCH, 1);
            p.setMargins(dp(1), dp(1), dp(1), 0);
            fnRow.addView(btn, p);
        }
        panel.addView(fnRow, lp(LP_MATCH, dp(26)));

        for (int i = 0; i < keyLabels.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);

            for (int j = 0; j < keyLabels[i].length; j++) {
                String label = keyLabels[i][j];
                int code = keyCodes[i][j];

                if (label.isEmpty()) {
                    // Part of space bar span — skip, handled by weight
                    continue;
                }

                Button btn = makeBtn(label, 12);
                float weight = 1f;

                if (label.equals("Space")) {
                    weight = 4f;
                }

                if (code == -1 || code == -2 || code == -3 || code == -4 || code == -5) {
                    // Modifier
                    btn.setTextColor(0xFF00AA00);
                    final int modCode = code;
                    btn.setOnClickListener(v -> toggleMod(modCode, btn));
                } else if (code == 0) {
                    // Spacer (part of space bar)
                    continue;
                } else {
                    final int kc = code;
                    btn.setOnClickListener(v -> { sendKey(getModByte(), kc); clearMods(); });
                }

                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LP_MATCH, weight);
                p.setMargins(dp(1), dp(1), dp(1), 0);
                row.addView(btn, p);
            }

            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LP_MATCH, 0, 1f);
            panel.addView(row, rp);
        }

        // PgUp/PgDn row
        LinearLayout pgRow = new LinearLayout(this);
        pgRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] pgLabels = {"PgU","PgD"};
        int[] pgCodes = {75, 78};
        // Add spacers to right-align
        View spacer = new View(this);
        pgRow.addView(spacer, new LinearLayout.LayoutParams(0, LP_MATCH, 10f));
        for (int i = 0; i < pgLabels.length; i++) {
            Button btn = makeBtn(pgLabels[i], 10);
            final int c = pgCodes[i];
            btn.setOnClickListener(v -> { sendKey(getModByte(), c); clearMods(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LP_MATCH, 1);
            p.setMargins(dp(1), dp(1), dp(1), 0);
            pgRow.addView(btn, p);
        }
        // Two more spacers to match arrow key positioning
        View spacer2 = new View(this);
        pgRow.addView(spacer2, new LinearLayout.LayoutParams(0, LP_MATCH, 1f));
        panel.addView(pgRow, lp(LP_MATCH, dp(24)));

        return panel;
    }

    // ---- UI Helpers ----

    private static final int LP_MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int LP_WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private Button makeBtn(String label, int textSize) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setTextColor(0xFF00FF00);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize);
        btn.setTypeface(Typeface.MONOSPACE);
        btn.setBackgroundColor(0xFF1A1A1A);
        btn.setPadding(0, 0, 0, 0);
        btn.setAllCaps(false);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        btn.setMinWidth(0);
        btn.setMinimumWidth(0);
        btn.setStateListAnimator(null);
        return btn;
    }

    private void toggleMod(int code, Button btn) {
        switch (code) {
            case -1: modShift = !modShift; break;
            case -2: modCtrl = !modCtrl; break;
            case -3: modAlt = !modAlt; break;
            case -4: modGui = !modGui; break;
            case -5: break; // Fn — local layer, not HID mod
        }
        boolean active = false;
        switch (code) {
            case -1: active = modShift; break;
            case -2: active = modCtrl; break;
            case -3: active = modAlt; break;
            case -4: active = modGui; break;
        }
        btn.setBackgroundColor(active ? 0xFF00FF00 : 0xFF1A1A1A);
        btn.setTextColor(active ? 0xFF000000 : 0xFF00AA00);
    }

    private int getModByte() {
        return (modCtrl?1:0)|(modShift?2:0)|(modAlt?4:0)|(modGui?8:0);
    }

    private void clearMods() {
        modCtrl = false; modAlt = false; modShift = false; modGui = false;
        handler.post(() -> clearModButtons(rootLayout));
    }

    private void clearModButtons(ViewGroup vg) {
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (child instanceof Button) {
                Button b = (Button) child;
                String t = b.getText().toString();
                if (t.equals("Shf")||t.equals("Ctrl")||t.equals("Alt")||t.equals("Gui")||t.equals("Fn")) {
                    b.setBackgroundColor(0xFF1A1A1A);
                    b.setTextColor(0xFF00AA00);
                }
            } else if (child instanceof ViewGroup) {
                clearModButtons((ViewGroup) child);
            }
        }
    }

    private void hideSystemUI() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    private int dp(int v) {
        return (int)(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    // ---- HID I/O ----

    private void setupHid() {
        try {
            String script = getFilesDir() + "/setup-hid.sh";
            extractAsset("setup-hid.sh", script);
            String[] suPaths = {"/system/bin/su","/system/xbin/su","/sbin/su",
                "/data/adb/ksu/bin/su","/data/adb/magisk/su","su"};
            for (String su : suPaths) {
                try {
                    Process p = Runtime.getRuntime().exec(new String[]{su,"-c","sh "+script});
                    if (p.waitFor() == 0) break;
                } catch (Exception ignored) {}
            }
            Thread.sleep(500);
        } catch (Exception ignored) {}
        openHid();
    }

    private void extractAsset(String name, String dest) {
        try {
            InputStream in = getAssets().open(name);
            FileOutputStream out = new FileOutputStream(dest);
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.close(); in.close();
        } catch (Exception ignored) {}
    }

    private void openHid() {
        File dev = new File(HIDG);
        if (!dev.exists()) {
            setStatus("No HID device — plug USB and relaunch");
            return;
        }
        try {
            hidFd = new FileOutputStream(dev);
            hidReady = true;
            setStatus("PhoneKB READY — KB + Trackpad active");
        } catch (Exception e) {
            setStatus("Can't open " + HIDG + ": " + e.getMessage());
        }
    }

    private void sendKey(int mod, int keycode) {
        if (!hidReady) return;
        byte[] press = {1,(byte)mod,0,(byte)keycode,0,0,0,0,0};
        byte[] release = {1,0,0,0,0,0,0,0,0};
        try {
            hidFd.write(press); hidFd.flush();
            Thread.sleep(20);
            hidFd.write(release); hidFd.flush();
        } catch (Exception ignored) {}
    }

    private void sendMouse(int buttons, int dx, int dy, int wheel) {
        if (!hidReady) return;
        dx = Math.max(-127,Math.min(127,dx));
        dy = Math.max(-127,Math.min(127,dy));
        wheel = Math.max(-127,Math.min(127,wheel));
        byte[] report = {2,(byte)buttons,(byte)dx,(byte)dy,(byte)wheel};
        try { hidFd.write(report); hidFd.flush(); } catch (Exception ignored) {}
    }

    private void sendClick(int button) {
        sendMouse(button,0,0,0);
        handler.postDelayed(() -> sendMouse(0,0,0,0), 50);
    }

    private void sendText(String text) {
        for (char ch : text.toCharArray()) {
            int[] hid = charToHid(ch);
            if (hid[1] != 0) { sendKey(hid[0],hid[1]); try{Thread.sleep(30);}catch(Exception ignored){} }
        }
    }

    private int[] charToHid(char ch) {
        if (ch>='a'&&ch<='z') return new int[]{0,4+(ch-'a')};
        if (ch>='A'&&ch<='Z') return new int[]{2,4+(ch-'A')};
        if (ch>='1'&&ch<='9') return new int[]{0,30+(ch-'1')};
        if (ch=='0') return new int[]{0,39};
        switch(ch) {
            case ' ': return new int[]{0,44}; case '\n': return new int[]{0,40};
            case '\t': return new int[]{0,43}; case '-': return new int[]{0,45};
            case '=': return new int[]{0,46}; case '[': return new int[]{0,47};
            case ']': return new int[]{0,48}; case '\\': return new int[]{0,49};
            case ';': return new int[]{0,51}; case '\'': return new int[]{0,52};
            case '`': return new int[]{0,53}; case ',': return new int[]{0,54};
            case '.': return new int[]{0,55}; case '/': return new int[]{0,56};
            case '!': return new int[]{2,30}; case '@': return new int[]{2,31};
            case '#': return new int[]{2,32}; case '$': return new int[]{2,33};
            case '%': return new int[]{2,34}; case '^': return new int[]{2,35};
            case '&': return new int[]{2,36}; case '*': return new int[]{2,37};
            case '(': return new int[]{2,38}; case ')': return new int[]{2,39};
            case '_': return new int[]{2,45}; case '+': return new int[]{2,46};
            case '{': return new int[]{2,47}; case '}': return new int[]{2,48};
            case '|': return new int[]{2,49}; case ':': return new int[]{2,51};
            case '"': return new int[]{2,52}; case '~': return new int[]{2,53};
            case '<': return new int[]{2,54}; case '>': return new int[]{2,55};
            case '?': return new int[]{2,56};
        }
        return new int[]{0,0};
    }

    private void setStatus(String msg) {
        handler.post(() -> statusView.setText(msg));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (hidFd != null) {
            try { hidFd.write(new byte[]{1,0,0,0,0,0,0,0,0}); hidFd.close(); }
            catch (Exception ignored) {}
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUI();
    }
}
