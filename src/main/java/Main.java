import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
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
            } else if (input.startsWith("type ")) {
                String commandToCheck = input.substring(5).trim();
                
                if (commandToCheck.equals("echo") || commandToCheck.equals("exit") || commandToCheck.equals("type")) {
                    System.out.println(commandToCheck + " is a shell builtin");
                } else {
                    String pathEnv = System.getenv("PATH");
                    boolean found = false;

                    if (pathEnv != null) {
                        String[] directories = pathEnv.split(File.pathSeparator);
                        for (String dir : directories) {
                            Path fullPath = Paths.get(dir, commandToCheck);
                            if (Files.exists(fullPath) && Files.isExecutable(fullPath)) {
                                System.out.println(commandToCheck + " is " + fullPath.toString());
                                found = true;
                                break;
                            }
                        }
                    }

                    if (!found) {
                        System.out.println(commandToCheck + ": not found");
                    }
                }
            } else {
                System.out.println(input + ": command not found");
            }
        }
        
        scanner.close();
    }
}