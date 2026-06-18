import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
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
            } else if (input.equals("pwd")) {
                System.out.println(System.getProperty("user.dir"));
            } else if (input.startsWith("cd ")) {
                String targetPath = input.substring(3).trim();
                
                if (targetPath.equals("~")) {
                    String homeDir = System.getenv("HOME");
                    if (homeDir != null) {
                        targetPath = homeDir;
                    }
                }

                Path currentPath = Paths.get(System.getProperty("user.dir"));
                Path resolvedPath = currentPath.resolve(targetPath).normalize();
                File directory = resolvedPath.toFile();
                
                if (directory.exists() && directory.isDirectory()) {
                    System.setProperty("user.dir", directory.getAbsolutePath());
                } else {
                    System.out.println("cd: " + targetPath + ": No such file or directory");
                }
            } else if (input.startsWith("type ")) {
                String commandToCheck = input.substring(5).trim();
                
                if (commandToCheck.equals("echo") || commandToCheck.equals("exit") || commandToCheck.equals("type") || commandToCheck.equals("pwd") || commandToCheck.equals("cd")) {
                    System.out.println(commandToCheck + " is a shell builtin");
                } else {
                    String fullPath = findInPath(commandToCheck);
                    if (fullPath != null) {
                        System.out.println(commandToCheck + " is " + fullPath);
                    } else {
                        System.out.println(commandToCheck + ": not found");
                    }
                }
            } else {
                String[] parts = input.split("\\s+");
                String command = parts[0];
                String fullPath = findInPath(command);

                if (fullPath != null) {
                    try {
                        List<String> commandWithArgs = new ArrayList<>();
                        commandWithArgs.add(command);
                        for (int i = 1; i < parts.length; i++) {
                            commandWithArgs.add(parts[i]);
                        }

                        ProcessBuilder processBuilder = new ProcessBuilder(commandWithArgs);
                        processBuilder.directory(new File(System.getProperty("user.dir")));
                        processBuilder.environment().put("PATH", System.getenv("PATH"));
                        processBuilder.inheritIO();
                        Process process = processBuilder.start();
                        process.waitFor();
                    } catch (IOException | InterruptedException e) {
                        System.out.println(command + ": command not found");
                    }
                } else {
                    System.out.println(command + ": command not found");
                }
            }
        }
        
        scanner.close();
    }

    private static String findInPath(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            String[] directories = pathEnv.split(File.pathSeparator);
            for (String dir : directories) {
                Path fullPath = Paths.get(dir, command);
                if (Files.exists(fullPath) && Files.isExecutable(fullPath)) {
                    return fullPath.toString();
                }
            }
        }
        return null;
    }
}