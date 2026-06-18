import java.util.Scanner;

public class Main {
    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");

            if (!scanner.hasNextLine()) {
                break;
            }

            String input = scanner.nextLine().trim();

            if (input.isEmpty()) {
                continue;
            }

            if (input.equals("exit") || input.startsWith("exit ")) {
                break;
            }

            if (input.startsWith("echo ")) {
                String arguments = input.substring(5);
                System.out.println(arguments);
            } else {
                System.out.println(input + ": command not found");
            }
        }
        
        scanner.close();
    }
}