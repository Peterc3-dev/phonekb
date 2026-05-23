package com.phonekb;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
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
import java.util.concurrent.Executor;

public class MainActivity extends Activity {

    private static final String HIDG = "/dev/hidg0";
    private static final int REQ_BT_PERMS = 1001;

    private static final byte[] HID_DESCRIPTOR = {
        0x05,0x01,0x09,0x06,(byte)0xA1,0x01,(byte)0x85,0x01,
        0x05,0x07,0x19,(byte)0xE0,0x29,(byte)0xE7,0x15,0x00,
        0x25,0x01,0x75,0x01,(byte)0x95,0x08,(byte)0x81,0x02,
        (byte)0x95,0x01,0x75,0x08,(byte)0x81,0x01,
        (byte)0x95,0x06,0x75,0x08,0x15,0x00,0x25,0x65,
        0x05,0x07,0x19,0x00,0x29,0x65,(byte)0x81,0x00,(byte)0xC0,
        0x05,0x01,0x09,0x02,(byte)0xA1,0x01,(byte)0x85,0x02,
        0x09,0x01,(byte)0xA1,0x00,
        0x05,0x09,0x19,0x01,0x29,0x03,0x15,0x00,0x25,0x01,
        (byte)0x95,0x03,0x75,0x01,(byte)0x81,0x02,
        (byte)0x95,0x01,0x75,0x05,(byte)0x81,0x01,
        0x05,0x01,0x09,0x30,0x09,0x31,0x09,0x38,
        0x15,(byte)0x81,0x25,0x7F,0x75,0x08,(byte)0x95,0x03,
        (byte)0x81,0x06,(byte)0xC0,(byte)0xC0
    };

    private enum Mode { USB, BLUETOOTH }
    private Mode currentMode = Mode.USB;

    private FileOutputStream hidFd;
    private boolean usbReady = false;

    private BluetoothAdapter btAdapter;
    private BluetoothHidDevice btHidDevice;
    private BluetoothDevice btHostDevice;
    private boolean btReady = false;
    private boolean btRegistered = false;

    private TextView statusView;
    private Button modeBtn;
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

    private static final int LP_MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int LP_WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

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

        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm != null) btAdapter = bm.getAdapter();

        new Thread(this::setupUsb).start();
    }

    private void applyLayout() {
        rootLayout.removeAllViews();
        LinearLayout.LayoutParams tpP = new LinearLayout.LayoutParams(0, LP_MATCH, 3.5f);
        LinearLayout.LayoutParams kbP = new LinearLayout.LayoutParams(0, LP_MATCH, 6.5f);
        if (trackpadOnLeft) {
            rootLayout.addView(trackpadPanel, tpP);
            rootLayout.addView(keyboardPanel, kbP);
        } else {
            rootLayout.addView(keyboardPanel, kbP);
            rootLayout.addView(trackpadPanel, tpP);
        }
    }

    // ---- Trackpad Panel ----

    private LinearLayout buildTrackpadPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(0xFF0A0A0A);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);

        Button swap = makeBtn("⇄", 14);
        swap.setBackgroundColor(0xFF0A0A0A);
        swap.setOnClickListener(v -> { trackpadOnLeft = !trackpadOnLeft; applyLayout(); });
        topBar.addView(swap, new LinearLayout.LayoutParams(0, LP_MATCH, 1));

        modeBtn = makeBtn("USB", 11);
        modeBtn.setBackgroundColor(0xFF002200);
        modeBtn.setOnClickListener(v -> toggleMode());
        topBar.addView(modeBtn, new LinearLayout.LayoutParams(0, LP_MATCH, 1));

        panel.addView(topBar, lp(LP_MATCH, dp(28)));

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
                        sendMouse(0, (int)dx, (int)dy, 0);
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

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        String[] bl = {"L","M","R"};
        int[] bc = {1, 4, 2};
        for (int i = 0; i < 3; i++) {
            Button b = makeBtn(bl[i], 12);
            final int c = bc[i];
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

        statusView = new TextView(this);
        statusView.setText("PhoneKB — initializing...");
        statusView.setTextColor(0xFF00FF00);
        statusView.setTypeface(Typeface.MONOSPACE);
        statusView.setTextSize(10);
        statusView.setPadding(dp(6), dp(2), dp(6), dp(2));
        statusView.setBackgroundColor(0xFF0A0A0A);
        panel.addView(statusView, lp(LP_MATCH, LP_WRAP));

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

        // F-key row
        String[] fnL = {"F1","F2","F3","F4","F5","F6","F7","F8","F9","F10","F11","F12","Hm","End"};
        int[] fnC = {58,59,60,61,62,63,64,65,66,67,68,69,74,77};
        LinearLayout fnRow = new LinearLayout(this);
        fnRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int j = 0; j < fnL.length; j++) {
            Button btn = makeBtn(fnL[j], 9);
            final int code = fnC[j];
            btn.setOnClickListener(v -> { sendKey(getModByte(), code); clearMods(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LP_MATCH, 1);
            p.setMargins(dp(1), dp(1), dp(1), 0);
            fnRow.addView(btn, p);
        }
        panel.addView(fnRow, lp(LP_MATCH, dp(26)));

        // Ortholinear grid
        String[][] kl = {
            {"Esc","1","2","3","4","5","6","7","8","9","0","-","=","Bk"},
            {"Tab","Q","W","E","R","T","Y","U","I","O","P","[","]","\\"},
            {"Cap","A","S","D","F","G","H","J","K","L",";","'","Ent","Del"},
            {"Shf","Z","X","C","V","B","N","M",",",".","/","Up","Shf","Ins"},
            {"Ctrl","Gui","Alt","","","Space","","","Alt","Fn","Lt","Dn","Rt","Esc"},
        };
        int[][] kc = {
            {41,30,31,32,33,34,35,36,37,38,39,45,46,42},
            {43,20,26,8,21,23,28,24,12,18,19,47,48,49},
            {57,4,22,7,9,10,11,13,14,15,51,52,40,76},
            {-1,29,27,6,25,5,17,16,54,55,56,82,-1,73},
            {-2,-4,-3,0,0,44,0,0,-3,-5,80,81,79,41},
        };

        for (int i = 0; i < kl.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = 0; j < kl[i].length; j++) {
                String label = kl[i][j];
                int code = kc[i][j];
                if (label.isEmpty() || code == 0) continue;
                Button btn = makeBtn(label, 12);
                float weight = label.equals("Space") ? 4f : 1f;
                if (code < 0) {
                    btn.setTextColor(0xFF00AA00);
                    final int mc = code;
                    btn.setOnClickListener(v -> toggleMod(mc, btn));
                } else {
                    final int fc = code;
                    btn.setOnClickListener(v -> { sendKey(getModByte(), fc); clearMods(); });
                }
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LP_MATCH, weight);
                p.setMargins(dp(1), dp(1), dp(1), 0);
                row.addView(btn, p);
            }
            panel.addView(row, new LinearLayout.LayoutParams(LP_MATCH, 0, 1f));
        }

        // PgUp/PgDn
        LinearLayout pgRow = new LinearLayout(this);
        pgRow.setOrientation(LinearLayout.HORIZONTAL);
        pgRow.addView(new View(this), new LinearLayout.LayoutParams(0, LP_MATCH, 10f));
        String[] pgL = {"PgU","PgD"};
        int[] pgC = {75, 78};
        for (int i = 0; i < pgL.length; i++) {
            Button btn = makeBtn(pgL[i], 10);
            final int c = pgC[i];
            btn.setOnClickListener(v -> { sendKey(getModByte(), c); clearMods(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LP_MATCH, 1);
            p.setMargins(dp(1), dp(1), dp(1), 0);
            pgRow.addView(btn, p);
        }
        pgRow.addView(new View(this), new LinearLayout.LayoutParams(0, LP_MATCH, 1f));
        panel.addView(pgRow, lp(LP_MATCH, dp(24)));

        return panel;
    }

    // ---- Mode Toggle ----

    private void toggleMode() {
        if (currentMode == Mode.USB) switchToBluetooth();
        else switchToUsb();
    }

    private void switchToUsb() {
        currentMode = Mode.USB;
        handler.post(() -> { modeBtn.setText("USB"); modeBtn.setBackgroundColor(0xFF002200); });
        if (btHidDevice != null && btHostDevice != null) {
            try { btHidDevice.disconnect(btHostDevice); } catch (SecurityException ignored) {}
        }
        btReady = false;
        if (!usbReady) new Thread(this::setupUsb).start();
        setStatus("USB mode" + (usbReady ? " — READY" : " — no HID device"));
    }

    private void switchToBluetooth() {
        if (btAdapter == null) { setStatus("No Bluetooth adapter"); return; }
        if (Build.VERSION.SDK_INT >= 31) {
            String[] perms = {"android.permission.BLUETOOTH_CONNECT",
                "android.permission.BLUETOOTH_ADVERTISE",
                "android.permission.BLUETOOTH_SCAN"};
            boolean need = false;
            for (String p : perms)
                if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) { need = true; break; }
            if (need) { requestPermissions(perms, REQ_BT_PERMS); return; }
        }
        currentMode = Mode.BLUETOOTH;
        handler.post(() -> { modeBtn.setText("BT"); modeBtn.setBackgroundColor(0xFF000044); });
        if (!btRegistered) setupBluetooth();
        else if (btReady) setStatus("BT mode — connected");
        else setStatus("BT mode — pair from target (\"PhoneKB\")");
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        if (req == REQ_BT_PERMS) {
            boolean ok = true;
            for (int r : res) if (r != PackageManager.PERMISSION_GRANTED) { ok = false; break; }
            if (ok) switchToBluetooth(); else setStatus("BT permissions denied");
        }
    }

    // ---- Bluetooth HID ----

    private void setupBluetooth() {
        setStatus("BT: registering HID device...");
        try {
            btAdapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
                @Override
                public void onServiceConnected(int profile, BluetoothProfile proxy) {
                    if (profile == BluetoothProfile.HID_DEVICE) {
                        btHidDevice = (BluetoothHidDevice) proxy;
                        registerBtHid();
                    }
                }
                @Override
                public void onServiceDisconnected(int profile) {
                    btHidDevice = null; btReady = false; btRegistered = false;
                    setStatus("BT: service disconnected");
                }
            }, BluetoothProfile.HID_DEVICE);
        } catch (SecurityException e) {
            setStatus("BT: permission error");
        }
    }

    private void registerBtHid() {
        if (btHidDevice == null) return;
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
            "PhoneKB", "Keyboard + Trackpad", "PhoneKB",
            BluetoothHidDevice.SUBCLASS1_COMBO, HID_DESCRIPTOR);
        Executor executor = handler::post;
        BluetoothHidDevice.Callback cb = new BluetoothHidDevice.Callback() {
            @Override
            public void onAppStatusChanged(BluetoothDevice dev, boolean registered) {
                btRegistered = registered;
                if (registered) setStatus("BT: ready — pair from target (\"PhoneKB\")");
                else setStatus("BT: unregistered");
            }
            @Override
            public void onConnectionStateChanged(BluetoothDevice device, int state) {
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    btHostDevice = device; btReady = true;
                    String name = "device";
                    try { name = device.getName(); } catch (SecurityException ignored) {}
                    setStatus("BT: connected to " + name);
                } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    btReady = false; btHostDevice = null;
                    setStatus("BT: disconnected — waiting...");
                }
            }
            @Override
            public void onGetReport(BluetoothDevice device, byte type, byte id, int bufferSize) {
                if (btHidDevice != null)
                    try { btHidDevice.replyReport(device, type, id, new byte[bufferSize]); }
                    catch (SecurityException ignored) {}
            }
            @Override
            public void onSetReport(BluetoothDevice device, byte type, byte id, byte[] data) {
                if (btHidDevice != null)
                    try { btHidDevice.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS); }
                    catch (SecurityException ignored) {}
            }
        };
        try { btHidDevice.registerApp(sdp, null, null, executor, cb); }
        catch (SecurityException e) { setStatus("BT: permission error registering"); }
    }

    // ---- HID I/O ----

    private void sendKey(int mod, int keycode) {
        byte[] press = {1,(byte)mod,0,(byte)keycode,0,0,0,0,0};
        byte[] release = {1,0,0,0,0,0,0,0,0};
        sendReport(press);
        try { Thread.sleep(20); } catch (Exception ignored) {}
        sendReport(release);
    }

    private void sendMouse(int buttons, int dx, int dy, int wheel) {
        dx = Math.max(-127, Math.min(127, dx));
        dy = Math.max(-127, Math.min(127, dy));
        wheel = Math.max(-127, Math.min(127, wheel));
        sendReport(new byte[]{2,(byte)buttons,(byte)dx,(byte)dy,(byte)wheel});
    }

    private void sendClick(int button) {
        sendMouse(button, 0, 0, 0);
        handler.postDelayed(() -> sendMouse(0, 0, 0, 0), 50);
    }

    private void sendText(String text) {
        for (char ch : text.toCharArray()) {
            int[] hid = charToHid(ch);
            if (hid[1] != 0) { sendKey(hid[0], hid[1]); try{Thread.sleep(30);}catch(Exception ignored){} }
        }
    }

    private void sendReport(byte[] report) {
        if (currentMode == Mode.USB && usbReady) {
            try { hidFd.write(report); hidFd.flush(); } catch (Exception ignored) {}
        } else if (currentMode == Mode.BLUETOOTH && btReady && btHidDevice != null && btHostDevice != null) {
            try {
                byte id = report[0];
                byte[] data = new byte[report.length - 1];
                System.arraycopy(report, 1, data, 0, data.length);
                btHidDevice.sendReport(btHostDevice, (int)id, data);
            } catch (SecurityException ignored) {}
        }
    }

    // ---- USB Setup ----

    private void setupUsb() {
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
        openUsbHid();
    }

    private void extractAsset(String name, String dest) {
        try {
            InputStream in = getAssets().open(name);
            FileOutputStream out = new FileOutputStream(dest);
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.close(); in.close();
        } catch (Exception ignored) {}
    }

    private void openUsbHid() {
        File dev = new File(HIDG);
        if (!dev.exists()) { setStatus("USB: no HID device — try BT mode"); return; }
        try {
            hidFd = new FileOutputStream(dev);
            usbReady = true;
            setStatus("PhoneKB READY — USB mode");
        } catch (Exception e) { setStatus("USB: can't open " + HIDG); }
    }

    // ---- UI Helpers ----

    private Button makeBtn(String label, int textSize) {
        Button btn = new Button(this);
        btn.setText(label); btn.setTextColor(0xFF00FF00);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize);
        btn.setTypeface(Typeface.MONOSPACE);
        btn.setBackgroundColor(0xFF1A1A1A);
        btn.setPadding(0,0,0,0); btn.setAllCaps(false);
        btn.setMinHeight(0); btn.setMinimumHeight(0);
        btn.setMinWidth(0); btn.setMinimumWidth(0);
        btn.setStateListAnimator(null);
        return btn;
    }

    private void toggleMod(int code, Button btn) {
        switch(code) {
            case -1: modShift=!modShift; break; case -2: modCtrl=!modCtrl; break;
            case -3: modAlt=!modAlt; break; case -4: modGui=!modGui; break;
        }
        boolean a = false;
        switch(code) {
            case -1: a=modShift; break; case -2: a=modCtrl; break;
            case -3: a=modAlt; break; case -4: a=modGui; break;
        }
        btn.setBackgroundColor(a ? 0xFF00FF00 : 0xFF1A1A1A);
        btn.setTextColor(a ? 0xFF000000 : 0xFF00AA00);
    }

    private int getModByte() {
        return (modCtrl?1:0)|(modShift?2:0)|(modAlt?4:0)|(modGui?8:0);
    }

    private void clearMods() {
        modCtrl=false; modAlt=false; modShift=false; modGui=false;
        handler.post(() -> clearModButtons(rootLayout));
    }

    private void clearModButtons(ViewGroup vg) {
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (child instanceof Button) {
                String t = ((Button)child).getText().toString();
                if (t.equals("Shf")||t.equals("Ctrl")||t.equals("Alt")||t.equals("Gui")||t.equals("Fn")) {
                    ((Button)child).setBackgroundColor(0xFF1A1A1A);
                    ((Button)child).setTextColor(0xFF00AA00);
                }
            } else if (child instanceof ViewGroup) clearModButtons((ViewGroup)child);
        }
    }

    private void hideSystemUI() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    private int dp(int v) { return (int)(v * getResources().getDisplayMetrics().density); }
    private LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    private void setStatus(String msg) { handler.post(() -> statusView.setText(msg)); }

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

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (hidFd != null) try { hidFd.write(new byte[]{1,0,0,0,0,0,0,0,0}); hidFd.close(); } catch (Exception ignored) {}
        if (btHidDevice != null) try { btHidDevice.unregisterApp(); } catch (SecurityException ignored) {}
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUI();
    }
}
