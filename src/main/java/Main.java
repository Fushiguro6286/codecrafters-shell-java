import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.Set;

public class Main {
    static Path currentDir = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
    record Job(int number, Process process, String command) {}
    static List<Job> jobs = new ArrayList<>();
    static final Set<String> BUILTINS = Set.of("echo", "exit", "type", "pwd", "cd", "jobs");

    static int nextAvailableJobNumber() {
        java.util.Set<Integer> used = new java.util.HashSet<>();
        for (Job j : jobs) used.add(j.number());
        int n = 1;
        while (used.contains(n)) n++;
        return n;
    }

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        while (true) {
            reapJobs();
            System.out.print("$ ");
            System.out.flush();
            if (!scanner.hasNextLine()) break;
            String input = scanner.nextLine().trim();
            if (input.isEmpty()) continue;

            List<String> tokens = parseArgs(input);
            if (tokens.isEmpty()) continue;

            // Handle pipeline
            if (tokens.contains("|")) {
                List<List<String>> segments = new ArrayList<>();
                List<String> seg = new ArrayList<>();
                for (String tok : tokens) {
                    if (tok.equals("|")) { segments.add(seg); seg = new ArrayList<>(); }
                    else seg.add(tok);
                }
                segments.add(seg);
                runPipeline(segments);
                continue;
            }

            // Extract output/error redirection
            String outputFile = null;
            boolean outputAppend = false;
            String errorFile = null;
            boolean errorAppend = false;
            List<String> cleanTokens = new ArrayList<>();
            for (int i = 0; i < tokens.size(); i++) {
                String tok = tokens.get(i);
                if ((tok.equals(">") || tok.equals("1>")) && i + 1 < tokens.size()) {
                    outputFile = tokens.get(++i); outputAppend = false;
                } else if ((tok.equals(">>") || tok.equals("1>>")) && i + 1 < tokens.size()) {
                    outputFile = tokens.get(++i); outputAppend = true;
                } else if (tok.equals("2>") && i + 1 < tokens.size()) {
                    errorFile = tokens.get(++i); errorAppend = false;
                } else if (tok.equals("2>>") && i + 1 < tokens.size()) {
                    errorFile = tokens.get(++i); errorAppend = true;
                } else {
                    cleanTokens.add(tok);
                }
            }
            tokens = cleanTokens;
            if (tokens.isEmpty()) continue;

            // Detect background job operator
            boolean background = !tokens.isEmpty() && tokens.get(tokens.size() - 1).equals("&");
            if (background) tokens = new ArrayList<>(tokens.subList(0, tokens.size() - 1));
            if (tokens.isEmpty()) continue;

            // Create redirection files eagerly (even if nothing is written)
            if (outputFile != null) new FileOutputStream(outputFile, outputAppend).close();
            if (errorFile != null) new FileOutputStream(errorFile, errorAppend).close();

            String command = tokens.get(0);
            List<String> cmdArgs = tokens.subList(1, tokens.size());

            if (command.equals("exit")) {
                int code = cmdArgs.isEmpty() ? 0 : Integer.parseInt(cmdArgs.get(0));
                System.exit(code);
            } else if (command.equals("jobs")) {
                for (int ji = 0; ji < jobs.size(); ji++) {
                    Job j = jobs.get(ji);
                    String marker = (ji == jobs.size() - 1) ? "+" : (ji == jobs.size() - 2) ? "-" : " ";
                    if (j.process().isAlive()) {
                        System.out.printf("[%d]%s  %-24s%s &%n", j.number(), marker, "Running", j.command());
                    } else {
                        System.out.printf("[%d]%s  %-24s%s%n", j.number(), marker, "Done", j.command());
                    }
                }
                jobs.removeIf(j -> !j.process().isAlive());
            } else if (command.equals("pwd")) {
                printLine(currentDir.toString(), outputFile, outputAppend, errorFile);
            } else if (command.equals("cd")) {
                String target = cmdArgs.isEmpty() ? null : cmdArgs.get(0);
                if (target == null) target = System.getenv("HOME");
                if (target == null) target = System.getProperty("user.home");
                if (target.equals("~")) {
                    target = System.getenv("HOME");
                    if (target == null) target = System.getProperty("user.home");
                }
                Path newDir = currentDir.resolve(target).normalize();
                if (Files.isDirectory(newDir)) {
                    currentDir = newDir;
                } else {
                    printErr("cd: " + target + ": No such file or directory", errorFile, errorAppend);
                }
            } else if (command.equals("echo")) {
                printLine(String.join(" ", cmdArgs), outputFile, outputAppend, errorFile);
            } else if (command.equals("type")) {
                String arg = cmdArgs.isEmpty() ? "" : cmdArgs.get(0);
                String msg;
                if (BUILTINS.contains(arg)) {
                    msg = arg + " is a shell builtin";
                } else {
                    String found = findInPath(arg);
                    msg = found != null ? arg + " is " + found : arg + ": not found";
                }
                printLine(msg, outputFile, outputAppend, errorFile);
            } else {
                String execPath = findInPath(command);
                if (execPath != null) {
                    List<String> cmd = new ArrayList<>();
                    cmd.add(command);
                    cmd.addAll(cmdArgs);
                    ProcessBuilder pb = new ProcessBuilder(cmd)
                        .directory(currentDir.toFile())
                        .inheritIO();
                    if (outputFile != null) {
                        if (outputAppend) pb.redirectOutput(ProcessBuilder.Redirect.appendTo(new File(outputFile)));
                        else pb.redirectOutput(new File(outputFile));
                    }
                    if (errorFile != null) {
                        if (errorAppend) pb.redirectError(ProcessBuilder.Redirect.appendTo(new File(errorFile)));
                        else pb.redirectError(new File(errorFile));
                    }
                    Process proc = pb.start();
                    if (background) {
                        int jobNum = nextAvailableJobNumber();
                        String cmdStr = String.join(" ", cmd);
                        jobs.add(new Job(jobNum, proc, cmdStr));
                        System.out.println("[" + jobNum + "] " + proc.pid());
                    } else {
                        proc.waitFor();
                    }
                } else {
                    System.out.println(command + ": command not found");
                }
            }
        }
    }

    static void runPipeline(List<List<String>> segments) throws Exception {
        int n = segments.size();

        // Fast path: all external — use OS-level pipe via startPipeline
        boolean allExternal = segments.stream().allMatch(s -> !s.isEmpty() && !BUILTINS.contains(s.get(0)));
        if (allExternal) {
            List<ProcessBuilder> pbs = new ArrayList<>();
            for (List<String> s : segments) {
                if (!s.isEmpty()) pbs.add(new ProcessBuilder(s).directory(currentDir.toFile()));
            }
            pbs.get(0).redirectInput(ProcessBuilder.Redirect.INHERIT);
            pbs.get(pbs.size() - 1).redirectOutput(ProcessBuilder.Redirect.INHERIT);
            for (ProcessBuilder pb : pbs) pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            List<Process> procs = ProcessBuilder.startPipeline(pbs);
            for (Process p : procs) p.waitFor();
            return;
        }

        // Mixed pipeline: connect segments with PipedStreams, run builtins in threads
        PipedOutputStream[] writeEnds = new PipedOutputStream[n - 1];
        PipedInputStream[] readEnds = new PipedInputStream[n - 1];
        for (int i = 0; i < n - 1; i++) {
            writeEnds[i] = new PipedOutputStream();
            readEnds[i] = new PipedInputStream(writeEnds[i]);
        }

        List<Thread> threads = new ArrayList<>();

        for (int i = 0; i < n; i++) {
            final List<String> seg = segments.get(i);
            final PipedInputStream stdinPipe = (i == 0) ? null : readEnds[i - 1];
            final PipedOutputStream stdoutPipe = (i == n - 1) ? null : writeEnds[i];

            if (!seg.isEmpty() && BUILTINS.contains(seg.get(0))) {
                // Drain stdin so upstream process doesn't block
                if (stdinPipe != null) {
                    Thread drainer = new Thread(() -> {
                        try { stdinPipe.transferTo(OutputStream.nullOutputStream()); } catch (Exception e) {}
                    });
                    drainer.setDaemon(true);
                    drainer.start();
                }
                Thread t = new Thread(() -> {
                    PrintStream ps = (stdoutPipe != null) ? new PrintStream(stdoutPipe) : System.out;
                    runBuiltinForPipeline(seg, ps);
                    ps.flush();
                    if (stdoutPipe != null) ps.close();
                });
                t.start();
                threads.add(t);
            } else {
                // External process
                ProcessBuilder pb = new ProcessBuilder(seg).directory(currentDir.toFile());
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                if (stdinPipe == null) pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                if (stdoutPipe == null) pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);

                Process p = pb.start();

                if (stdinPipe != null) {
                    OutputStream procIn = p.getOutputStream();
                    Thread feeder = new Thread(() -> {
                        try { stdinPipe.transferTo(procIn); procIn.close(); } catch (Exception e) {}
                    });
                    feeder.setDaemon(true);
                    feeder.start();
                }

                if (stdoutPipe != null) {
                    java.io.InputStream procOut = p.getInputStream();
                    Thread drainer = new Thread(() -> {
                        try { procOut.transferTo(stdoutPipe); stdoutPipe.close(); } catch (Exception e) {}
                    });
                    drainer.start();
                    threads.add(drainer);
                }

                Process fp = p;
                Thread waiter = new Thread(() -> { try { fp.waitFor(); } catch (Exception e) {} });
                waiter.start();
                threads.add(waiter);
            }
        }

        for (Thread t : threads) t.join();
    }

    static void runBuiltinForPipeline(List<String> seg, PrintStream out) {
        String cmd = seg.get(0);
        List<String> args = seg.subList(1, seg.size());
        switch (cmd) {
            case "echo" -> out.println(String.join(" ", args));
            case "pwd"  -> out.println(currentDir.toString());
            case "type" -> {
                String arg = args.isEmpty() ? "" : args.get(0);
                if (BUILTINS.contains(arg)) {
                    out.println(arg + " is a shell builtin");
                } else {
                    String found = findInPath(arg);
                    out.println(found != null ? arg + " is " + found : arg + ": not found");
                }
            }
        }
    }

    static void printLine(String msg, String outputFile, boolean append, String errorFile) throws Exception {
        if (outputFile != null) {
            try (PrintStream ps = new PrintStream(new FileOutputStream(outputFile, append))) {
                ps.println(msg);
            }
        } else {
            System.out.println(msg);
        }
    }

    static void printErr(String msg, String errorFile, boolean append) throws Exception {
        if (errorFile != null) {
            try (PrintStream ps = new PrintStream(new FileOutputStream(errorFile, append))) {
                ps.println(msg);
            }
        } else {
            System.err.println(msg);
        }
    }

    static void reapJobs() {
        List<Job> done = new ArrayList<>();
        for (int ji = 0; ji < jobs.size(); ji++) {
            Job j = jobs.get(ji);
            if (!j.process().isAlive()) {
                String marker = (ji == jobs.size() - 1) ? "+" : (ji == jobs.size() - 2) ? "-" : " ";
                System.out.printf("[%d]%s  %-24s%s%n", j.number(), marker, "Done", j.command());
                done.add(j);
            }
        }
        jobs.removeAll(done);
    }

    static List<String> parseArgs(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (inSingleQuote) {
                if (c == '\'') inSingleQuote = false;
                else current.append(c);
            } else if (inDoubleQuote) {
                if (c == '"') {
                    inDoubleQuote = false;
                } else if (c == '\\' && i + 1 < input.length()) {
                    char next = input.charAt(i + 1);
                    if (next == '"' || next == '\\') {
                        current.append(next);
                        i++;
                    } else {
                        current.append(c);
                    }
                } else {
                    current.append(c);
                }
            } else {
                if (c == '\\' && i + 1 < input.length()) {
                    current.append(input.charAt(++i));
                } else if (c == '\'') inSingleQuote = true;
                else if (c == '"') inDoubleQuote = true;
                else if (c == ' ' || c == '\t') {
                    if (current.length() > 0) {
                        args.add(current.toString());
                        current = new StringBuilder();
                    }
                } else {
                    current.append(c);
                }
            }
        }
        if (current.length() > 0) {
            args.add(current.toString());
        }
        return args;
    }

    static String findInPath(String command) {
        String path = System.getenv("PATH");
        if (path == null) return null;
        for (String dir : path.split(File.pathSeparator)) {
            File f = new File(dir, command);
            if (f.isFile() && f.canExecute()) return f.getPath();
        }
        return null;
    }
}
