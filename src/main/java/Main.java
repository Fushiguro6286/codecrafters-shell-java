import java.util.Scanner;
import java.util.Set;

public class Main {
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
            Set<String> builtins = Set.of("echo", "exit", "type");
            if (command.equals("exit")) {
                int code = (parts.length > 1) ? Integer.parseInt(parts[1]) : 0;
                System.exit(code);
            } else if (command.equals("echo")) {
                System.out.println(parts.length > 1 ? parts[1] : "");
            } else if (command.equals("type")) {
                String arg = parts.length > 1 ? parts[1] : "";
                if (builtins.contains(arg)) {
                    System.out.println(arg + " is a shell builtin");
                } else {
                    System.out.println(arg + ": not found");
                }
            } else {
                System.out.println(command + ": command not found");
            }
        }
    }
}
