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
        String commandString;
        String status;
        List<Process> processes; // Track all processes in the pipeline

        BackgroundJob(int jobId, String commandString, List<Process> processes) {
            this.jobId = jobId;
            this.commandString = commandString;
            this.status = "Running";
            this.processes = processes;
        }

        // A pipeline job is alive if ANY process in the pipeline is still running
        boolean isAlive() {
            for (Process p : processes) {
                if (p.isAlive()) {
                    return true;
                }
            }
            return false;
        }
    }

    private static void reapCompletedJobs(boolean isAutomaticPromptCheck) {
        for (BackgroundJob job : activeJobs) {
            if (job.status.equals("Running") && !job.isAlive()) {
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
                if (!iterator.next().isAlive()) {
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

            // --- Pipeline Splitter Logic ---
            List<List<String>> pipelineStages = new ArrayList<>();
            List<String> currentStage = new ArrayList<>();
            
            for (String token : tokens) {
                if (token.equals("|")) {
                    if (!currentStage.isEmpty()) {
                        pipelineStages.add(new ArrayList<>(currentStage));
                        currentStage.clear();
                    }
                } else {
                    currentStage.add(token);
                }
            }
            if (!currentStage.isEmpty()) {
                pipelineStages.add(currentStage);
            }

            // Fallback for single builtins
            if (pipelineStages.size() == 1) {
                String command = pipelineStages.get(0).get(0);
                if (command.equals("echo") || command.equals("pwd") || command.equals("cd") || command.equals("type") || command.equals("jobs")) {
                    executeBuiltin(command, pipelineStages.get(0));
                    continue;
                }
            }

            // Run pipeline stages via ProcessBuilder sequence
            try {
                List<ProcessBuilder> builders = new ArrayList<>();

                for (int stageIdx = 0; stageIdx < pipelineStages.size(); stageIdx++) {
                    // FIX: Scoped redirection variables inside the loop per stage
                    String redirectOutFile = null;
                    boolean appendOut = false;

                    List<String> stageTokens = pipelineStages.get(stageIdx);
                    List<String> cmdTokens = new ArrayList<>();
                    
                    // Look for redirection tokens inside the specific stage
                    for (int i = 0; i < stageTokens.size(); i++) {
                        String t = stageTokens.get(i);
                        if (t.equals(">") || t.equals("1>")) {
                            if (i + 1 < stageTokens.size()) {
                                redirectOutFile = stageTokens.get(i + 1);
                                appendOut = false;
                                break;
                            }
                        } else if (t.equals(">>") || t.equals("1>>")) {
                            if (i + 1 < stageTokens.size()) {
                                redirectOutFile = stageTokens.get(i + 1);
                                appendOut = true;
                                break;
                            }
                        } else {
                            cmdTokens.add(t);
                        }
                    }

                    if (cmdTokens.isEmpty()) continue;

                    String resolvedPath = findInPath(cmdTokens.get(0));
                    if (resolvedPath == null) {
                        System.err.println(cmdTokens.get(0) + ": command not found");
                        builders.clear();
                        break;
                    }
                    cmdTokens.set(0, resolvedPath);

                    ProcessBuilder pb = new ProcessBuilder(cmdTokens);
                    pb.directory(new File(System.getProperty("user.dir")));
                    pb.environment().put("PATH", System.getenv("PATH"));

                    // Setup system IO inherits for ends of the pipeline if no overrides occur
                    if (stageIdx == 0) {
                        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                    }
                    if (stageIdx == pipelineStages.size() - 1) {
                        if (redirectOutFile != null) {
                            pb.redirectOutput(appendOut ? ProcessBuilder.Redirect.appendTo(new File(redirectOutFile)) 
                                                        : ProcessBuilder.Redirect.to(new File(redirectOutFile)));
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        }
                    }
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    builders.add(pb);
                }

                if (builders.isEmpty()) {
                    continue;
                }

                // Native pipeline executor: Pipes stdout(N) directly into stdin(N+1) concurrently
                List<Process> processes = ProcessBuilder.startPipeline(builders);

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

                    long leadPid = processes.get(0).pid();
                    System.out.println("[" + assignedJobId + "] " + leadPid);

                    // Reconstruct command string
                    StringBuilder cmdStrBuilder = new StringBuilder();
                    for (int i = 0; i < tokens.size(); i++) {
                        cmdStrBuilder.append(tokens.get(i));
                        if (i < tokens.size() - 1) cmdStrBuilder.append(" ");
                    }

                    activeJobs.add(new BackgroundJob(assignedJobId, cmdStrBuilder.toString(), processes));
                } else {
                    // In foreground execution, block until the LAST command finishes
                    processes.get(processes.size() - 1).waitFor();

                    // FIX: Actively clean up lingering upstream pipe commands (e.g., tail -f)
                    for (Process p : processes) {
                        if (p.isAlive()) {
                            p.destroy();
                        }
                    }
                }

            } catch (IOException | InterruptedException e) {
                System.err.println("Pipeline execution failed: " + e.getMessage());
            }
        }
    }

    private static void executeBuiltin(String command, List<String> commandTokens) {
        if (command.equals("echo")) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < commandTokens.size(); i++) {
                sb.append(commandTokens.get(i));
                if (i < commandTokens.size() - 1) sb.append(" ");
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
                if (i == size - 1) marker = '+';
                else if (i == size - 2) marker = '-';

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
                if (homeDir != null) targetPath = homeDir;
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
                if (fullPath != null) System.out.println(commandToCheck + " is " + fullPath);
                else System.out.println(commandToCheck + ": not found");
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
                if (c == '\'') { inSingleQuotes = false; hasChars = true; }
                else currentToken.append(c);
            } else if (inDoubleQuotes) {
                if (c == '\\') {
                    if (i + 1 < input.length()) {
                        char next = input.charAt(i + 1);
                        if (next == '"' || next == '\\' || next == '$' || next == '`') {
                            currentToken.append(next); i++;
                        } else currentToken.append(c);
                    } else currentToken.append(c);
                } else if (c == '"') { inDoubleQuotes = false; hasChars = true; }
                else currentToken.append(c);
            } else {
                if (c == '\\') {
                    if (i + 1 < input.length()) { i++; currentToken.append(input.charAt(i)); hasChars = true; }
                } else if (c == '\'') { inSingleQuotes = true; hasChars = true; }
                else if (c == '"') { inDoubleQuotes = true; hasChars = true; }
                else if (Character.isWhitespace(c)) {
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
        // FIX: Directly support absolute or relative paths gracefully
        if (command.contains("/") || command.contains("\\")) {
            Path p = Paths.get(command);
            if (Files.exists(p) && Files.isExecutable(p)) {
                return p.toAbsolutePath().toString();
            }
            return null;
        }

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