package com.lxy.qrcodereceiver.ui;

import com.lxy.qrcodereceiver.capture.QrScanner;
import com.lxy.qrcodereceiver.capture.ScreenGrabber;
import com.lxy.qrcodereceiver.cli.Options;
import com.lxy.qrcodereceiver.core.RestoredPayload;
import com.lxy.qrcodereceiver.hotkey.HotkeyManager;
import com.lxy.qrcodereceiver.protocol.PayloadType;
import com.lxy.qrcodereceiver.service.ResultSaver;
import com.lxy.qrcodereceiver.service.ScanService;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.AWTException;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ReceiverWindow extends JFrame {

    private final ScanService scanService;
    private final ResultSaver saver;
    private final HotkeyManager hotkeys;
    private final JLabel statusLabel = new JLabel("就绪");
    private final JTextArea contentArea = new JTextArea(18, 64);
    private final JButton toggleButton = new JButton("开始扫码");
    private final AtomicBoolean closed = new AtomicBoolean();

    public ReceiverWindow(Options options) throws AWTException, IOException {
        super("QR 接收端");
        this.saver = new ResultSaver(options.outputDir());
        this.scanService = new ScanService(
                new ScreenGrabber(options.region()),
                new QrScanner(),
                options.intervalMs(),
                new UiListener());
        this.hotkeys = new HotkeyManager(this::toggleScan, this::scanOnce, this::stopScan);

        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));

        contentArea.setEditable(false);
        contentArea.setLineWrap(true);
        contentArea.setWrapStyleWord(true);
        contentArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        contentArea.setText("""
                热键: Ctrl+Alt+Q 开始/停止扫码 · Ctrl+Alt+R 扫一次 · Esc 停止
                输出目录: """ + saver.outputDir() + """

                首次在 macOS 使用时，请到“系统设置 → 隐私与安全性”中为终端 / Java
                开启“屏幕录制”与“辅助功能”权限。
                """);

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        JButton onceButton = new JButton("扫描一次");
        JButton clearButton = new JButton("清空");
        toolbar.add(toggleButton);
        toolbar.add(onceButton);
        toolbar.add(clearButton);
        toolbar.add(statusLabel);

        JLabel hotkeyLabel = new JLabel();
        JLabel hint = buildHotkeyHint(options, hotkeyLabel);

        toggleButton.addActionListener(e -> toggleScan());
        onceButton.addActionListener(e -> scanOnce());
        clearButton.addActionListener(e -> contentArea.setText(""));

        add(toolbar, BorderLayout.NORTH);
        add(new JScrollPane(contentArea), BorderLayout.CENTER);
        add(hint, BorderLayout.SOUTH);

        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent event) {
                shutdown();
            }
        });
        Runtime.getRuntime().addShutdownHook(new Thread(this::shutdown, "qr-receiver-shutdown"));

        setMinimumSize(new Dimension(720, 460));
        pack();
        setLocationRelativeTo(null);
    }

    private JLabel buildHotkeyHint(Options options, JLabel hotkeyLabel) {
        if (!options.hotkeys()) {
            hotkeyLabel.setText("全局快捷键已禁用 (--no-hotkey)");
        } else if (hotkeys.register()) {
            hotkeyLabel.setText("全局快捷键已启用: Ctrl+Alt+Q 开始/停止 · Ctrl+Alt+R 扫一次 · Esc 停止");
        } else {
            hotkeyLabel.setText("全局快捷键不可用：请为终端 / Java 授予“辅助功能”权限，或直接使用窗口按钮");
        }
        return hotkeyLabel;
    }

    private void toggleScan() {
        SwingUtilities.invokeLater(() -> {
            scanService.toggle();
            toggleButton.setText(scanService.isScanning() ? "停止扫码" : "开始扫码");
        });
    }

    private void scanOnce() {
        scanService.scanOnce();
    }

    private void stopScan() {
        SwingUtilities.invokeLater(() -> {
            scanService.stop();
            toggleButton.setText("开始扫码");
        });
    }

    private void shutdown() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        hotkeys.unregister();
        scanService.shutdown();
        dispose();
    }

    private final class UiListener implements ScanService.Listener {
        @Override
        public void onStatus(String message) {
            SwingUtilities.invokeLater(() -> statusLabel.setText(message));
        }

        @Override
        public void onProgress(int received, int total) {
            SwingUtilities.invokeLater(() -> statusLabel.setText("已接收 " + received + "/" + total + " 帧"));
        }

        @Override
        public void onComplete(RestoredPayload payload) {
            Path saved;
            try {
                saved = saver.save(payload);
            } catch (IOException e) {
                onError("保存失败: " + e.getMessage());
                return;
            }
            SwingUtilities.invokeLater(() -> {
                toggleButton.setText("开始扫码");
                if (payload.type() == PayloadType.TEXT) {
                    contentArea.setText(payload.text());
                    contentArea.setCaretPosition(0);
                    statusLabel.setText("接收完成: 文本 " + payload.data().length + " 字节");
                } else {
                    String name = payload.fileName() == null ? "(未命名)" : payload.fileName();
                    contentArea.setText("接收完成: 文件 " + name + " (" + payload.data().length + " 字节)\n"
                            + "已保存到:\n" + saved);
                    statusLabel.setText("接收完成: " + name);
                }
            });
        }

        @Override
        public void onError(String message) {
            SwingUtilities.invokeLater(() -> statusLabel.setText(message));
        }
    }
}
