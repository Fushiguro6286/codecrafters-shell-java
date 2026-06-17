import java.util.Scanner;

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
            if (command.equals("exit")) {
                int code = (parts.length > 1) ? Integer.parseInt(parts[1]) : 0;
                System.exit(code);
            } else if (command.equals("echo")) {
                System.out.println(parts.length > 1 ? parts[1] : "");
            } else {
                System.out.println(input + ": command not found");
            }
        }
    }
}
