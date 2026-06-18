import java.util.Scanner;

public class Main {
    public static void main(String[] args) {
        // Create a scanner to read user input from the standard input stream
        Scanner scanner = new Scanner(System.util.in);

        while (true) {
            // Display the prompt with a trailing space
            System.out.print("$ ");

            // Wait for user input
            if (!scanner.hasNextLine()) {
                break; // Exit if the input stream is closed (e.g., Ctrl+D)
            }

            String input = scanner.nextLine().trim();

            // Handle empty input (if the user just hits Enter)
            if (input.isEmpty()) {
                continue;
            }

            // For this stage, we treat all inputs as invalid commands
            System.out.println(input + ": command not found");
        }
        
        scanner.close();
    }
}