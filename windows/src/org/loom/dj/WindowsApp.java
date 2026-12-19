/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;

public final class WindowsApp {
    private final JFrame window = new JFrame("Klepto DJ - Windows preparation");
    private final JTextField ffmpeg = new JTextField("ffmpeg");
    private final JTextField output = new JTextField();
    private final javax.swing.JPasswordField pairing = new javax.swing.JPasswordField();
    private final JTextField phoneFolder = new JTextField("PC Tracks");
    private final JTextArea status = new JTextArea(18, 68);
    private final JButton chooseTracks = new JButton("Choose tracks and analyze");
    private final JButton autoCues = new JButton("Auto cues for prepared folder");
    private final JButton sendTracks = new JButton("Send prepared tracks");
    private final List<Path> tracks = new ArrayList<>();

    private WindowsApp() {
        window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        java.net.URL icon = WindowsApp.class.getResource("/org/loom/dj/app-icon.png");
        if (icon == null)
            throw new IllegalStateException("The application icon is missing.");
        window.setIconImage(new javax.swing.ImageIcon(icon).getImage());
        JPanel settings = new JPanel(new GridLayout(4, 1));
        JPanel executableRow = new JPanel(new BorderLayout(6, 0));
        executableRow.add(new JLabel("FFmpeg executable"), BorderLayout.WEST);
        executableRow.add(ffmpeg, BorderLayout.CENTER);
        JButton chooseFfmpeg = new JButton("Browse");
        chooseFfmpeg.addActionListener(event -> chooseFfmpeg());
        executableRow.add(chooseFfmpeg, BorderLayout.EAST);
        settings.add(executableRow);
        JPanel outputRow = new JPanel(new BorderLayout(6, 0));
        outputRow.add(new JLabel("Prepared folder"), BorderLayout.WEST);
        outputRow.add(output, BorderLayout.CENTER);
        JButton chooseOutput = new JButton("Browse");
        chooseOutput.addActionListener(event -> chooseOutput());
        outputRow.add(chooseOutput, BorderLayout.EAST);
        settings.add(outputRow);
        JPanel pairingRow = new JPanel(new BorderLayout(6, 0));
        pairingRow.add(new JLabel("Phone pairing code"), BorderLayout.WEST);
        pairingRow.add(pairing, BorderLayout.CENTER);
        settings.add(pairingRow);
        JPanel folderRow = new JPanel(new BorderLayout(6, 0));
        folderRow.add(new JLabel("Phone library folder"), BorderLayout.WEST);
        folderRow.add(phoneFolder, BorderLayout.CENTER);
        settings.add(folderRow);
        window.add(settings, BorderLayout.NORTH);
        status.setEditable(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.setText("Prepare tracks with the same beat-grid engine as the phone.\n"
                + "On the phone, open Settings and choose Receive Prepared Tracks.\n");
        window.add(new JScrollPane(status), BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT));
        chooseTracks.addActionListener(event -> chooseTracks());
        actions.add(chooseTracks);
        autoCues.addActionListener(event -> autoCueFolder());
        actions.add(autoCues);
        sendTracks.addActionListener(event -> sendTracks());
        actions.add(sendTracks);
        window.add(actions, BorderLayout.SOUTH);
        window.pack();
        window.setLocationByPlatform(true);
    }

    private void chooseFfmpeg() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Select ffmpeg.exe");
        if (chooser.showOpenDialog(window) == JFileChooser.APPROVE_OPTION)
            ffmpeg.setText(chooser.getSelectedFile().getAbsolutePath());
    }

    private void chooseOutput() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(window) == JFileChooser.APPROVE_OPTION)
            output.setText(chooser.getSelectedFile().getAbsolutePath());
    }

    private void chooseTracks() {
        if (output.getText().isBlank() || !Files.isDirectory(Path.of(output.getText()))) {
            JOptionPane.showMessageDialog(window, "Choose an existing prepared folder first.");
            return;
        }
        if (ffmpeg.getText().isBlank()) {
            JOptionPane.showMessageDialog(window, "Choose the FFmpeg executable first.");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setMultiSelectionEnabled(true);
        chooser.setFileFilter(new FileNameExtensionFilter("Audio files",
                "mp3", "wav", "flac", "m4a", "aac", "ogg", "opus", "aiff", "aif", "wma"));
        if (chooser.showOpenDialog(window) != JFileChooser.APPROVE_OPTION)
            return;
        tracks.clear();
        for (File file : chooser.getSelectedFiles())
            tracks.add(file.toPath());
        Path ffmpegPath = Path.of(ffmpeg.getText());
        Path destination = Path.of(output.getText());
        chooseTracks.setEnabled(false);
        autoCues.setEnabled(false);
        sendTracks.setEnabled(false);
        new SwingWorker<Void, String>() {
            @Override
            protected Void doInBackground() {
                for (Path track : tracks) {
                    Path prepared = destination.resolve(track.getFileName().toString() + ".kldj");
                    if (Files.exists(prepared)) {
                        publish("Skipped existing: " + prepared.getFileName());
                        continue;
                    }
                    publish("Analyzing: " + track.getFileName());
                    try {
                        double bpm = DesktopAnalyzer.analyze(track, prepared, ffmpegPath);
                        publish(String.format(Locale.ROOT, "Prepared: %s (%.1f BPM)",
                                track.getFileName(), bpm));
                    } catch (IOException | RuntimeException exception) {
                        publish("Failed: " + track.getFileName() + ": " + exception.getMessage());
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        publish("Analysis interrupted.");
                        break;
                    }
                }
                return null;
            }

            @Override
            protected void process(List<String> messages) {
                for (String message : messages)
                    status.append(message + "\n");
                status.setCaretPosition(status.getDocument().getLength());
            }

            @Override
            protected void done() {
                chooseTracks.setEnabled(true);
                autoCues.setEnabled(true);
                sendTracks.setEnabled(true);
                status.append("Analysis finished.\n");
            }
        }.execute();
    }

    private void autoCueFolder() {
        if (output.getText().isBlank() || !Files.isDirectory(Path.of(output.getText()))) {
            JOptionPane.showMessageDialog(window, "Choose an existing prepared folder first.");
            return;
        }
        Path folder = Path.of(output.getText());
        List<Path> bundles;
        try (java.util.stream.Stream<Path> files = Files.list(folder)) {
            bundles = files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".kldj"))
                    .filter(path -> !path.getFileName().toString().toLowerCase(Locale.ROOT)
                            .endsWith(".autocues.kldj"))
                    .sorted().collect(java.util.stream.Collectors.toList());
        } catch (IOException exception) {
            JOptionPane.showMessageDialog(window, "Could not read the prepared folder: " + exception.getMessage());
            return;
        }
        if (bundles.isEmpty()) {
            JOptionPane.showMessageDialog(window, "No prepared .kldj tracks were found in that folder.");
            return;
        }
        chooseTracks.setEnabled(false);
        autoCues.setEnabled(false);
        sendTracks.setEnabled(false);
        new SwingWorker<Void, String>() {
            @Override protected Void doInBackground() {
                for (Path track : bundles) {
                    String name = track.getFileName().toString();
                    Path destination = track.resolveSibling(name.substring(0, name.length() - 5)
                            + ".autocues.kldj");
                    try {
                        long[] cues = AutoCueBundle.create(track, destination);
                        publish(String.format(Locale.ROOT,
                                "Suggested cues for %s: intro %.1fs, break %.1fs, drop %.1fs",
                                name, cues[0] / 1000.0, cues[1] / 1000.0, cues[2] / 1000.0));
                    } catch (IOException | RuntimeException exception) {
                        publish("No cue package for " + name + ": " + exception.getMessage());
                    }
                }
                return null;
            }
            @Override protected void process(List<String> messages) {
                for (String message : messages)
                    status.append(message + "\n");
            }
            @Override protected void done() {
                chooseTracks.setEnabled(true);
                autoCues.setEnabled(true);
                sendTracks.setEnabled(true);
                status.append("Automatic cue detection finished. Review suggestions before use.\n");
            }
        }.execute();
    }

    private void sendTracks() {
        String code = new String(pairing.getPassword());
        String folder = phoneFolder.getText().trim();
        if (code.isBlank() || folder.isEmpty()) {
            JOptionPane.showMessageDialog(window, "Enter the phone pairing code and destination folder.");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        if (!output.getText().isBlank() && Files.isDirectory(Path.of(output.getText())))
            chooser.setCurrentDirectory(Path.of(output.getText()).toFile());
        chooser.setMultiSelectionEnabled(true);
        chooser.setFileFilter(new FileNameExtensionFilter("Prepared tracks", "kldj"));
        if (chooser.showOpenDialog(window) != JFileChooser.APPROVE_OPTION)
            return;
        List<Path> selected = new ArrayList<>();
        for (File file : chooser.getSelectedFiles())
            selected.add(file.toPath());
        chooseTracks.setEnabled(false);
        autoCues.setEnabled(false);
        sendTracks.setEnabled(false);
        new SwingWorker<Void, String>() {
            @Override protected Void doInBackground() {
                for (Path track : selected) {
                    publish("Sending: " + track.getFileName());
                    try {
                        publish("Received: " + DesktopSender.send(code, folder, track));
                    } catch (IOException | java.security.GeneralSecurityException | RuntimeException exception) {
                        publish("Not received: " + track.getFileName() + ": " + exception.getMessage());
                    }
                }
                return null;
            }
            @Override protected void process(List<String> messages) {
                for (String message : messages)
                    status.append(message + "\n");
            }
            @Override protected void done() {
                chooseTracks.setEnabled(true);
                autoCues.setEnabled(true);
                sendTracks.setEnabled(true);
                status.append("Transfer finished.\n");
            }
        }.execute();
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new WindowsApp().window.setVisible(true));
    }
}
