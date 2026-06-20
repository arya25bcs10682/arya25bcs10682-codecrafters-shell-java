import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Scanner;

public class Main {
    private static final List<BackgroundJob> activeJobs = new ArrayList<>();

    private static class BackgroundJob {
        int jobId;
        long pid;
        String commandString;
        String status;
        Process process;

        BackgroundJob(int jobId, long pid, String commandString, Process process) {
            this.jobId = jobId;
            this.pid = pid;
            this.commandString = commandString;
            this.status = "Running";
            this.process = process;
        }
    }

    private static void reapCompletedJobs(boolean isAutomaticPromptCheck) {
        for (BackgroundJob job : activeJobs) {
            if (job.status.equals("Running") && !job.process.isAlive()) {
                job.status = "Done";
            }
        }

        if (isAutomaticPromptCheck) {
            int size = activeJobs.size();
            for (int i = 0; i < size; i++) {
                BackgroundJob job = activeJobs.get(i);

                char marker = ' ';
                if (i == size - 1) {
                    marker = '+';
                } else if (i == size - 2) {
                    marker = '-';
                }

                if (job.status.equals("Done")) {
                    String paddedStatus = String.format("%-24s", job.status);
                    System.out.println("[" + job.jobId + "]" + marker + "  " + paddedStatus + job.commandString);
                }
            }

            Iterator<BackgroundJob> iterator = activeJobs.iterator();
            while (iterator.hasNext()) {
                if (iterator.next().status.equals("Done")) {
                    iterator.remove();
                }
            }
        }
    }

    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            reapCompletedJobs(true);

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

            boolean isBackground = false;
            if (tokens.get(tokens.size() - 1).equals("&")) {
                isBackground = true;
                tokens.remove(tokens.size() - 1);
            }

            if (tokens.isEmpty()) {
                continue;
            }

            String redirectOutFile = null;
            String redirectErrFile = null;
            boolean appendOut = false;
            boolean appendErr = false;
            int redirectIndex = -1;

            for (int i = 0; i < tokens.size(); i++) {
                String token = tokens.get(i);
                if (token.equals(">") || token.equals("1>")) {
                    if (i + 1 < tokens.size()) {
                        redirectOutFile = tokens.get(i + 1);
                        appendOut = false;
                        redirectIndex = i;
                        break;
                    }
                } else if (token.equals(">>") || token.equals("1>>")) {
                    if (i + 1 < tokens.size()) {
                        redirectOutFile = tokens.get(i + 1);
                        appendOut = true;
                        redirectIndex = i;
                        break;
                    }
                } else if (token.equals("2>")) {
                    if (i + 1 < tokens.size()) {
                        redirectErrFile = tokens.get(i + 1);
                        appendErr = false;
                        redirectIndex = i;
                        break;
                    }
                } else if (token.equals("2>>")) {
                    if (i + 1 < tokens.size()) {
                        redirectErrFile = tokens.get(i + 1);
                        appendErr = true;
                        redirectIndex = i;
                        break;
                    }
                }
            }

            List<String> commandTokens;
            if (redirectIndex != -1) {
                commandTokens = tokens.subList(0, redirectIndex);
            } else {
                commandTokens = tokens;
            }

            if (commandTokens.isEmpty()) {
                continue;
            }

            String command = commandTokens.get(0);

            PrintStream originalOut = System.out;
            PrintStream originalErr = System.err;
            PrintStream fileOut = null;
            PrintStream fileErr = null;

            if (redirectOutFile != null) {
                try {
                    File file = new File(redirectOutFile);
                    File parent = file.getParentFile();
                    if (parent != null && !parent.exists()) {
                        parent.mkdirs();
                    }
                    fileOut = new PrintStream(new FileOutputStream(file, appendOut));
                    System.setOut(fileOut);
                } catch (IOException e) {
                    System.err.println("Failed to redirect output: " + e.getMessage());
                    continue;
                }
            }

            if (redirectErrFile != null) {
                try {
                    File file = new File(redirectErrFile);
                    File parent = file.getParentFile();
                    if (parent != null && !parent.exists()) {
                        parent.mkdirs();
                    }
                    fileErr = new PrintStream(new FileOutputStream(file, appendErr));
                    System.setErr(fileErr);
                } catch (IOException e) {
                    System.setOut(originalOut);
                    System.err.println("Failed to redirect error: " + e.getMessage());
                    continue;
                }
            }

            try {
                if (command.equals("echo")) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 1; i < commandTokens.size(); i++) {
                        sb.append(commandTokens.get(i));
                        if (i < commandTokens.size() - 1) {
                            sb.append(" ");
                        }
                    }
                    System.out.println(sb.toString());
                } else if (command.equals("pwd")) {
                    System.out.println(System.getProperty("user.dir"));
                } else if (command.equals("jobs")) {
                    reapCompletedJobs(false);

                    int size = activeJobs.size();
                    for (int i = 0; i < size; i++) {
                        BackgroundJob job = activeJobs.get(i);

                        char marker = ' ';
                        if (i == size - 1) {
                            marker = '+';
                        } else if (i == size - 2) {
                            marker = '-';
                        }

                        String paddedStatus = String.format("%-24s", job.status);

                        if (job.status.equals("Done")) {
                            System.out.println("[" + job.jobId + "]" + marker + "  " + paddedStatus + job.commandString);
                        } else {
                            System.out.println("[" + job.jobId + "]" + marker + "  " + paddedStatus + job.commandString + " &");
                        }
                    }

                    Iterator<BackgroundJob> iterator = activeJobs.iterator();
                    while (iterator.hasNext()) {
                        if (iterator.next().status.equals("Done")) {
                            iterator.remove();
                        }
                    }
                } else if (command.equals("cd")) {
                    String targetPath = commandTokens.size() > 1 ? commandTokens.get(1) : "";
                    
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
                        System.err.println("cd: " + targetPath + ": No such file or directory");
                    }
                } else if (command.equals("type")) {
                    String commandToCheck = commandTokens.size() > 1 ? commandTokens.get(1) : "";
                    
                    if (commandToCheck.equals("echo") || commandToCheck.equals("exit") || commandToCheck.equals("type") || commandToCheck.equals("pwd") || commandToCheck.equals("cd") || commandToCheck.equals("jobs")) {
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
                            List<String> commandWithArgs = new ArrayList<>(commandTokens);
                            ProcessBuilder processBuilder = new ProcessBuilder(commandWithArgs);
                            processBuilder.directory(new File(System.getProperty("user.dir")));
                            processBuilder.environment().put("PATH", System.getenv("PATH"));
                            
                            if (redirectOutFile != null) {
                                if (appendOut) {
                                    processBuilder.redirectOutput(ProcessBuilder.Redirect.appendTo(new File(redirectOutFile)));
                                } else {
                                    processBuilder.redirectOutput(new File(redirectOutFile));
                                }
                            } else {
                                processBuilder.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                            }

                            if (redirectErrFile != null) {
                                if (appendErr) {
                                    processBuilder.redirectError(ProcessBuilder.Redirect.appendTo(new File(redirectErrFile)));
                                } else {
                                    processBuilder.redirectError(new File(redirectErrFile));
                                }
                            } else {
                                processBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
                            }
                            
                            Process process = processBuilder.start();
                            
                            if (isBackground) {
                                int assignedJobId = 1;
                                if (!activeJobs.isEmpty()) {
                                    int maxId = 0;
                                    for (BackgroundJob activeJob : activeJobs) {
                                        if (activeJob.jobId > maxId) {
                                            maxId = activeJob.jobId;
                                        }
                                    }
                                    assignedJobId = maxId + 1;
                                }

                                long pid = process.pid();
                                System.out.println("[" + assignedJobId + "] " + pid);
                                
                                StringBuilder cmdStrBuilder = new StringBuilder();
                                for (int i = 0; i < commandTokens.size(); i++) {
                                    cmdStrBuilder.append(commandTokens.get(i));
                                    if (i < commandTokens.size() - 1) {
                                        cmdStrBuilder.append(" ");
                                    }
                                }
                                
                                activeJobs.add(new BackgroundJob(assignedJobId, pid, cmdStrBuilder.toString(), process));
                            } else {
                                process.waitFor();
                            }
                        } catch (IOException | InterruptedException e) {
                            System.err.println(command + ": command not found");
                        }
                    } else {
                        System.err.println(command + ": command not found");
                    }
                }
            } finally {
                if (fileOut != null) {
                    fileOut.close();
                    System.setOut(originalOut);
                }
                if (fileErr != null) {
                    fileErr.close();
                    System.setErr(originalErr);
                }
            }
        }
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