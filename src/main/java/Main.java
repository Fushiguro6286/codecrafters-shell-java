import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.Set;

public class Main {
    static Path currentDir = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        while (true) {
            System.out.print("$ ");
            System.out.flush();
            if (!scanner.hasNextLine()) break;
            String input = scanner.nextLine().trim();
            if (input.isEmpty()) continue;

            List<String> tokens = parseArgs(input);
            if (tokens.isEmpty()) continue;
            String command = tokens.get(0);
            List<String> cmdArgs = tokens.subList(1, tokens.size());

            Set<String> builtins = Set.of("echo", "exit", "type", "pwd", "cd");
            if (command.equals("exit")) {
                int code = cmdArgs.isEmpty() ? 0 : Integer.parseInt(cmdArgs.get(0));
                System.exit(code);
            } else if (command.equals("pwd")) {
                System.out.println(currentDir.toString());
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
                    System.out.println("cd: " + target + ": No such file or directory");
                }
            } else if (command.equals("echo")) {
                System.out.println(String.join(" ", cmdArgs));
            } else if (command.equals("type")) {
                String arg = cmdArgs.isEmpty() ? "" : cmdArgs.get(0);
                if (builtins.contains(arg)) {
                    System.out.println(arg + " is a shell builtin");
                } else {
                    String found = findInPath(arg);
                    if (found != null) {
                        System.out.println(arg + " is " + found);
                    } else {
                        System.out.println(arg + ": not found");
                    }
                }
            } else {
                String execPath = findInPath(command);
                if (execPath != null) {
                    List<String> cmd = new ArrayList<>();
                    cmd.add(command);
                    cmd.addAll(cmdArgs);
                    new ProcessBuilder(cmd)
                        .directory(currentDir.toFile())
                        .inheritIO()
                        .start()
                        .waitFor();
                } else {
                    System.out.println(command + ": command not found");
                }
            }
        }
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
