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
            String[] parts = input.split("\\s+", 2);
            String command = parts[0];
            Set<String> builtins = Set.of("echo", "exit", "type", "pwd", "cd");
            if (command.equals("exit")) {
                int code = (parts.length > 1) ? Integer.parseInt(parts[1]) : 0;
                System.exit(code);
            } else if (command.equals("pwd")) {
                System.out.println(currentDir.toString());
            } else if (command.equals("cd")) {
                String target = parts.length > 1 ? parts[1] : System.getenv("HOME");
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
                System.out.println(parts.length > 1 ? parts[1] : "");
            } else if (command.equals("type")) {
                String arg = parts.length > 1 ? parts[1] : "";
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
                    if (parts.length > 1) {
                        for (String arg : parts[1].split("\\s+")) cmd.add(arg);
                    }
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
