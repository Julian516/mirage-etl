package fr.mirage.desktop.ssh;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Tunnel SSH automatique vers le master du cluster.
 *
 * <p>Utilise le client OpenSSH du système (présent sur Windows 10/11 dans
 * {@code C:\Windows\System32\OpenSSH\ssh.exe} et sur Linux) :
 *
 * <pre>ssh -N -L {localPort}:{remoteHost}:{remotePort} -p {sshPort} {sshUser}@{sshHost}</pre>
 *
 * <p>Le processus est lancé au démarrage de l'application (si le tunnel est
 * activé), surveillé, et peut être relancé depuis l'interface. Les journaux
 * sont transmis à la console d'exécution.
 */
public class SshTunnelService {

    private final ConnectionSettings settings;
    private final Consumer<String> log;

    private Process process;
    private Thread monitor;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public SshTunnelService(ConnectionSettings settings, Consumer<String> log) {
        this.settings = settings;
        this.log = log;
    }

    public boolean isRunning() {
        return running.get() && process != null && process.isAlive();
    }

    public String statusLine() {
        if (!settings.tunnelEnabled()) {
            return "Tunnel SSH désactivé";
        }
        if (isRunning()) {
            return "Tunnel SSH actif : localhost:" + settings.localPort() + " → "
                    + settings.sshUser() + "@" + settings.sshHost() + ":" + settings.remoteHost() + ":" + settings.remotePort()
                    + " · Grafana sur localhost:" + settings.grafanaLocalPort();
        }
        return "Tunnel SSH arrêté";
    }

    /** Démarre le tunnel si la configuration l'exige (appelé au lancement). */
    public void startIfEnabled() {
        if (settings.tunnelEnabled()) {
            start();
        } else {
            log.accept("[SSH] Tunnel désactivé (configuration) — connexion directe sur " + settings.backendUrl());
        }
    }

    /** Ouvre le tunnel (démarre le processus OpenSSH en arrière-plan). */
    public synchronized void start() {
        if (isRunning()) {
            log.accept("[SSH] Tunnel déjà actif.");
            return;
        }
        stop();
        if (settings.sshKeyFile() == null || settings.sshKeyFile().isBlank()) {
            log.accept("[SSH] Aucune clé privée configurée — le tunnel doit s'authentifier par clé "
                    + "(ou par un agent ssh) ; sans cela il restera muet.");
        }
        List<String> command = buildCommand();
        log.accept("[SSH] Ouverture du tunnel : " + String.join(" ", command));
        try {
            process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start();
            running.set(true);
            monitor = new Thread(this::drain, "mirage-ssh-tunnel");
            monitor.setDaemon(true);
            monitor.start();
        } catch (IOException e) {
            running.set(false);
            log.accept("[SSH] Échec du lancement : " + e.getMessage());
        }
    }

    /** Force la réouverture : tue le processus courant (même « actif ») puis rouvre. */
    public synchronized void restart() {
        stop();
        start();
    }

    /** Ferme le tunnel et arrête le processus OpenSSH. */
    public synchronized void stop() {
        Process current = process;
        process = null;
        running.set(false);
        if (current != null) {
            current.destroy();
            try {
                if (!current.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    current.destroyForcibly();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (monitor != null) {
            monitor.interrupt();
        }
    }

    /** Arrêt propre à la fermeture de l'application. */
    public void shutdown() {
        stop();
        log.accept("[SSH] Tunnel fermé.");
    }

    private List<String> buildCommand() {
        List<String> command = new ArrayList<>();
        command.add(findSshExecutable());
        command.add("-N");
        // redirection de l'API du backend
        command.add("-L");
        command.add(settings.localPort() + ":" + settings.remoteHost() + ":" + settings.remotePort());
        // redirection de Grafana (même master, port 3000 par défaut)
        command.add("-L");
        command.add(settings.grafanaLocalPort() + ":" + settings.remoteHost() + ":" + settings.grafanaRemotePort());
        command.add("-p");
        command.add(String.valueOf(settings.sshPort()));
        command.add("-o");
        command.add("ExitOnForwardFailure=yes");
        command.add("-o");
        command.add("ServerAliveInterval=30");
        command.add("-o");
        command.add("StrictHostKeyChecking=accept-new");
        if (settings.sshKeyFile() != null && !settings.sshKeyFile().isBlank()) {
            command.add("-i");
            command.add(settings.sshKeyFile());
        }
        command.add(settings.sshUser() + "@" + settings.sshHost());
        return command;
    }

    /** Localise le client OpenSSH du système. */
    private static String findSshExecutable() {
        String windowsSsh = "C:\\Windows\\System32\\OpenSSH\\ssh.exe";
        if (Files.isExecutable(Path.of(windowsSsh))) {
            return windowsSsh;
        }
        return "ssh";
    }

    /** Lit la sortie du processus tant qu'il vit, puis journalise la fin. */
    private void drain() {
        Process current = process;
        if (current == null) {
            return;
        }
        try (InputStream in = current.getInputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                String line = new String(buffer, 0, read, StandardCharsets.UTF_8).trim();
                if (!line.isEmpty()) {
                    log.accept("[SSH] " + line);
                }
            }
        } catch (IOException ignored) {
            // le flux se ferme à l'arrêt du processus
        }
        int exit = -1;
        try {
            exit = current.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (running.compareAndSet(true, false)) {
            log.accept("[SSH] Tunnel fermé (code " + exit + ").");
        }
    }
}
