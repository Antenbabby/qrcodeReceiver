package com.lxy.qrcodereceiver.ui;

import com.lxy.qrcodereceiver.capture.QrScanner;
import com.lxy.qrcodereceiver.capture.ScreenGrabber;
import com.lxy.qrcodereceiver.cli.Options;
import com.lxy.qrcodereceiver.core.RestoredPayload;
import com.lxy.qrcodereceiver.hotkey.HotkeyManager;
import com.lxy.qrcodereceiver.logging.ReceiverLog;
import com.lxy.qrcodereceiver.platform.Platform;
import com.lxy.qrcodereceiver.protocol.PayloadType;
import com.lxy.qrcodereceiver.service.Diagnostics;
import com.lxy.qrcodereceiver.service.ResultSaver;
import com.lxy.qrcodereceiver.service.ScanService;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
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
    private final ScreenGrabber grabber;
    private final QrScanner scanner;
    private final JLabel statusLabel = new JLabel("就绪");
    private final JTextArea contentArea = new JTextArea(18, 64);
    private final JTextArea logArea = new JTextArea(18, 64);
    private final JButton toggleButton = new JButton("开始扫码");
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ReceiverLog.Sink logSink = this::appendLog;

    public ReceiverWindow(Options options) throws AWTException, IOException {
        super("QR 接收端");
        this.saver = new ResultSaver(options.outputDir());
        this.grabber = new ScreenGrabber(options.region(), options.capture());
        this.scanner = new QrScanner();
        this.scanService = new ScanService(grabber, scanner, options.intervalMs(), new UiListener());
        this.hotkeys = new HotkeyManager(this::toggleScan, this::scanOnce, this::stopScan);

        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));

        contentArea.setEditable(false);
        contentArea.setLineWrap(true);
        contentArea.setWrapStyleWord(true);
        contentArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        contentArea.setText("""
                热键: """ + Platform.hotkeySummary() + """

                输出目录: """ + saver.outputDir() + """

                截屏方式: """ + grabber.describe() + """


                详细日志见“运行日志”页和输出目录下的 qr-receiver.log。
                """ + Platform.firstRunHint() + """
                """);

        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        JButton onceButton = new JButton("扫描一次");
        JButton diagnoseButton = new JButton("诊断");
        JButton clearButton = new JButton("清空");
        toolbar.add(toggleButton);
        toolbar.add(onceButton);
        toolbar.add(diagnoseButton);
        toolbar.add(clearButton);
        toolbar.add(statusLabel);

        JLabel hotkeyLabel = new JLabel();
        JLabel hint = buildHotkeyHint(options, hotkeyLabel);

        toggleButton.addActionListener(e -> toggleScan());
        onceButton.addActionListener(e -> scanOnce());
        diagnoseButton.addActionListener(e -> diagnose());
        clearButton.addActionListener(e -> contentArea.setText(""));

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("接收内容", new JScrollPane(contentArea));
        tabs.addTab("运行日志", new JScrollPane(logArea));

        add(toolbar, BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);
        add(hint, BorderLayout.SOUTH);

        ReceiverLog.addSink(logSink);
        ReceiverLog.info("界面启动，输出目录: " + saver.outputDir());
        ReceiverLog.info("截屏方式: " + grabber.describe());
        ReceiverLog.info(hotkeyLabel.getText());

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
            hotkeyLabel.setText("全局快捷键已启用: " + Platform.hotkeySummary());
        } else {
            hotkeyLabel.setText("全局快捷键不可用：" + Platform.hotkeyHint());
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

    private void diagnose() {
        statusLabel.setText("正在诊断…");
        new SwingWorker<Diagnostics.Report, Void>() {
            @Override
            protected Diagnostics.Report doInBackground() throws Exception {
                return Diagnostics.capture(grabber, scanner, saver.outputDir());
            }

            @Override
            protected void done() {
                try {
                    Diagnostics.Report report = get();
                    contentArea.setText(report.summary());
                    contentArea.setCaretPosition(0);
                    statusLabel.setText(report.captures().isEmpty()
                            ? "诊断完成：没有可用屏幕"
                            : "诊断完成，截图已保存");
                    ReceiverLog.info("诊断完成: " + report.summary().replace('\n', ' '));
                } catch (Exception e) {
                    ReceiverLog.error("诊断失败: " + e.getMessage());
                    statusLabel.setText("诊断失败: " + e.getMessage());
                }
            }
        }.execute();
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
        ReceiverLog.info("界面关闭");
        ReceiverLog.removeSink(logSink);
        hotkeys.unregister();
        scanService.shutdown();
        ReceiverLog.close();
        dispose();
    }

    private void appendLog(String line) {
        SwingUtilities.invokeLater(() -> {
            if (logArea.getDocument().getLength() > 300_000) {
                logArea.replaceRange("", 0, 100_000);
            }
            logArea.append(line);
            logArea.append("\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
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
                ReceiverLog.error("保存失败: " + e.getMessage());
                SwingUtilities.invokeLater(() -> statusLabel.setText("保存失败: " + e.getMessage()));
                return;
            }
            ReceiverLog.info("接收完成并保存: " + payload.type() + " " + payload.data().length
                    + "B -> " + saved);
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
