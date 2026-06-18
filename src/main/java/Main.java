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

            List<String> tokens = parseArguments(input);
            if (tokens.isEmpty()) {
                continue;
            }

            String command = tokens.get(0);

            if (command.equals("echo")) {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i < tokens.size(); i++) {
                    sb.append(tokens.get(i));
                    if (i < tokens.size() - 1) {
                        sb.append(" ");
                    }
                }
                System.out.println(sb.toString());
            } else if (command.equals("pwd")) {
                System.out.println(System.getProperty("user.dir"));
            } else if (command.equals("cd")) {
                String targetPath = tokens.size() > 1 ? tokens.get(1) : "";
                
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
            } else if (command.equals("type")) {
                String commandToCheck = tokens.size() > 1 ? tokens.get(1) : "";
                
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
                String fullPath = findInPath(command);

                if (fullPath != null) {
                    try {
                        List<String> commandWithArgs = new ArrayList<>();
                        commandWithArgs.add(command);
                        for (int i = 1; i < tokens.size(); i++) {
                            commandWithArgs.add(tokens.get(i));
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

    private static List<String> parseArguments(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder currentToken = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        boolean hasChars = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (inSingleQuotes) {
                if (c == '\'') {
                    inSingleQuotes = false;
                    hasChars = true;
                } else {
                    currentToken.append(c);
                }
            } else if (inDoubleQuotes) {
                if (c == '\\') {
                    if (i + 1 < input.length()) {
                        char next = input.charAt(i + 1);
                        if (next == '"' || next == '\\' || next == '$' || next == '`') {
                            currentToken.append(next);
                            i++;
                        } else {
                            currentToken.append(c);
                        }
                    } else {
                        currentToken.append(c);
                    }
                } else if (c == '"') {
                    inDoubleQuotes = false;
                    hasChars = true;
                } else {
                    currentToken.append(c);
                }
            } else {
                if (c == '\\') {
                    if (i + 1 < input.length()) {
                        i++;
                        currentToken.append(input.charAt(i));
                        hasChars = true;
                    }
                } else if (c == '\'') {
                    inSingleQuotes = true;
                    hasChars = true;
                } else if (c == '"') {
                    inDoubleQuotes = true;
                    hasChars = true;
                } else if (Character.isWhitespace(c)) {
                    if (currentToken.length() > 0 || hasChars) {
                        tokens.add(currentToken.toString());
                        currentToken.setLength(0);
                        hasChars = false;
                    }
                } else {
                    currentToken.append(c);
                }
            }
        }

        if (currentToken.length() > 0 || hasChars) {
            tokens.add(currentToken.toString());
        }

        return tokens;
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