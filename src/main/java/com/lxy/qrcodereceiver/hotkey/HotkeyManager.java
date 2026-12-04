package com.lxy.qrcodereceiver.hotkey;

import com.github.kwhat.jnativehook.GlobalScreen;
import com.github.kwhat.jnativehook.NativeHookException;
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 全局快捷键：Ctrl+Alt+Q 开始/停止，Ctrl+Alt+R 扫一次，Esc 停止。
 * 注册失败时由 {@link com.lxy.qrcodereceiver.platform.Platform#hotkeyHint()} 给出平台相关说明：
 * macOS 需要“辅助功能”授权；Windows 通常是热键被占用或当前会话不允许键盘钩子。
 */
public final class HotkeyManager implements NativeKeyListener {
    private final Runnable onToggle;
    private final Runnable onScanOnce;
    private final Runnable onStop;
    private final long debounceMs;
    private volatile boolean registered;
    private long lastToggle;
    private long lastScanOnce;

    public HotkeyManager(Runnable onToggle, Runnable onScanOnce, Runnable onStop) {
        this(onToggle, onScanOnce, onStop, 400);
    }

    HotkeyManager(Runnable onToggle, Runnable onScanOnce, Runnable onStop, long debounceMs) {
        this.onToggle = onToggle;
        this.onScanOnce = onScanOnce;
        this.onStop = onStop;
        this.debounceMs = debounceMs;
    }

    public boolean register() {
        Logger logger = Logger.getLogger(GlobalScreen.class.getPackage().getName());
        logger.setLevel(Level.WARNING);
        logger.setUseParentHandlers(false);
        try {
            GlobalScreen.registerNativeHook();
        } catch (NativeHookException e) {
            return false;
        }
        GlobalScreen.addNativeKeyListener(this);
        registered = true;
        return true;
    }

    public void unregister() {
        if (!registered) {
            return;
        }
        registered = false;
        GlobalScreen.removeNativeKeyListener(this);
        try {
            GlobalScreen.unregisterNativeHook();
        } catch (NativeHookException ignored) {
        }
    }

    @Override
    public void nativeKeyPressed(NativeKeyEvent event) {
        int keyCode = event.getKeyCode();
        if (keyCode == NativeKeyEvent.VC_ESCAPE) {
            onStop.run();
            return;
        }
        int required = NativeKeyEvent.CTRL_MASK | NativeKeyEvent.ALT_MASK;
        if ((event.getModifiers() & required) != required) {
            return;
        }
        long now = System.currentTimeMillis();
        if (keyCode == NativeKeyEvent.VC_Q) {
            if (now - lastToggle >= debounceMs) {
                lastToggle = now;
                onToggle.run();
            }
        } else if (keyCode == NativeKeyEvent.VC_R) {
            if (now - lastScanOnce >= debounceMs) {
                lastScanOnce = now;
                onScanOnce.run();
            }
        }
    }

    @Override
    public void nativeKeyReleased(NativeKeyEvent event) {
    }

    @Override
    public void nativeKeyTyped(NativeKeyEvent event) {
    }
}
