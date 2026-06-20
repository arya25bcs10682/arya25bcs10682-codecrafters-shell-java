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
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;

public class Main {
    private static final List<BackgroundJob> activeJobs = new ArrayList<>();

    private static class BackgroundJob {
        int jobId;
        String commandString;
        String status;
        List<Process> processes;

        BackgroundJob(int jobId, String commandString, List<Process> processes) {
            this.jobId = jobId;
            this.commandString = commandString;
            this.status = "Running";
            this.processes = processes;
        }

        boolean isCompleted() {
            for (Process p : processes) {
                try {
                    p.exitValue();
                } catch (IllegalThreadStateException e) {
                    return false;
                }
            }
            return true;
        }
    }

    private static void reapCompletedJobs(boolean isAutomaticPromptCheck) {
        for (BackgroundJob job : activeJobs) {
            if (job.status.equals("Running") && job.isCompleted()) {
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

            if (pipelineStages.size() == 1) {
                String command = pipelineStages.get(0).get(0);
                if (command.equals("echo") || command.equals("pwd") || command.equals("cd") || command.equals("type")
                        || command.equals("jobs")) {
                    executeBuiltinWithRedirection(command, pipelineStages.get(0));
                    continue;
                }
            }

            if (pipelineStages.size() > 1) {
                boolean containsBuiltin = false;
                for (List<String> stage : pipelineStages) {
                    if (!stage.isEmpty() && isBuiltinCommand(stage.get(0))) {
                        containsBuiltin = true;
                        break;
                    }
                }
                if (containsBuiltin) {
                    executeMixedPipeline(pipelineStages);
                    continue;
                }
            }

            try {
                List<ProcessBuilder> builders = new ArrayList<>();

                for (int stageIdx = 0; stageIdx < pipelineStages.size(); stageIdx++) {
                    String redirectOutFile = null;
                    boolean appendOut = false;

                    // Added tracking variables for stderr redirection
                    String redirectErrFile = null;
                    boolean appendErr = false;

                    List<String> stageTokens = pipelineStages.get(stageIdx);
                    List<String> cmdTokens = new ArrayList<>();

                    // Fixed loop to check for both stdout and stderr without breaking early
                    for (int i = 0; i < stageTokens.size(); i++) {
                        String t = stageTokens.get(i);
                        if (t.equals(">") || t.equals("1>")) {
                            if (i + 1 < stageTokens.size()) {
                                redirectOutFile = stageTokens.get(i + 1);
                                appendOut = false;
                                i++;
                            }
                        } else if (t.equals(">>") || t.equals("1>>")) {
                            if (i + 1 < stageTokens.size()) {
                                redirectOutFile = stageTokens.get(i + 1);
                                appendOut = true;
                                i++;
                            }
                        } else if (t.equals("2>")) { // Handle stderr overwrite
                            if (i + 1 < stageTokens.size()) {
                                redirectErrFile = stageTokens.get(i + 1);
                                appendErr = false;
                                i++;
                            }
                        } else if (t.equals("2>>")) { // Handle stderr append
                            if (i + 1 < stageTokens.size()) {
                                redirectErrFile = stageTokens.get(i + 1);
                                appendErr = true;
                                i++;
                            }
                        } else {
                            cmdTokens.add(t);
                        }
                    }

                    if (cmdTokens.isEmpty())
                        continue;

                    String resolvedPath = findInPath(cmdTokens.get(0));
                    if (resolvedPath == null) {
                        System.err.println(cmdTokens.get(0) + ": command not found");
                        builders.clear();
                        break;
                    }

                    ProcessBuilder pb = new ProcessBuilder(cmdTokens);
                    pb.directory(new File(System.getProperty("user.dir")));
                    pb.environment().put("PATH", System.getenv("PATH"));

                    if (stageIdx == 0) {
                        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                    }
                    if (stageIdx == pipelineStages.size() - 1) {
                        if (redirectOutFile != null) {
                            File outFile = new File(redirectOutFile);
                            File parent = outFile.getParentFile();
                            if (parent != null && !parent.exists())
                                parent.mkdirs();

                            pb.redirectOutput(appendOut ? ProcessBuilder.Redirect.appendTo(outFile)
                                    : ProcessBuilder.Redirect.to(outFile));
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        }
                    }

                    // Apply stderr redirection configurations gracefully
                    if (redirectErrFile != null) {
                        File errFile = new File(redirectErrFile);
                        File parent = errFile.getParentFile();
                        if (parent != null && !parent.exists())
                            parent.mkdirs();

                        pb.redirectError(appendErr ? ProcessBuilder.Redirect.appendTo(errFile)
                                : ProcessBuilder.Redirect.to(errFile));
                    } else {
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    }

                    builders.add(pb);
                }

                if (builders.isEmpty()) {
                    continue;
                }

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

                    StringBuilder cmdStrBuilder = new StringBuilder();
                    for (int i = 0; i < tokens.size(); i++) {
                        cmdStrBuilder.append(tokens.get(i));
                        if (i < tokens.size() - 1)
                            cmdStrBuilder.append(" ");
                    }

                    activeJobs.add(new BackgroundJob(assignedJobId, cmdStrBuilder.toString(), processes));
                } else {
                    processes.get(processes.size() - 1).waitFor();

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

    private static void executeBuiltinWithRedirection(String command, List<String> rawTokens) {
        List<String> cmdTokens = new ArrayList<>();
        String redirectOutFile = null;
        boolean appendOut = false;
        String redirectErrFile = null;
        boolean appendErr = false;

        for (int i = 0; i < rawTokens.size(); i++) {
            String t = rawTokens.get(i);
            if (t.equals(">") || t.equals("1>")) {
                if (i + 1 < rawTokens.size()) {
                    redirectOutFile = rawTokens.get(++i);
                    appendOut = false;
                }
            } else if (t.equals(">>") || t.equals("1>>")) {
                if (i + 1 < rawTokens.size()) {
                    redirectOutFile = rawTokens.get(++i);
                    appendOut = true;
                }
            } else if (t.equals("2>")) {
                if (i + 1 < rawTokens.size()) {
                    redirectErrFile = rawTokens.get(++i);
                    appendErr = false;
                }
            } else if (t.equals("2>>")) {
                if (i + 1 < rawTokens.size()) {
                    redirectErrFile = rawTokens.get(++i);
                    appendErr = true;
                }
            } else {
                cmdTokens.add(t);
            }
        }

        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        PrintStream fileOutStream = null;
        PrintStream fileErrStream = null;

        try {
            if (redirectOutFile != null) {
                File outFile = new File(redirectOutFile);
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists())
                    parent.mkdirs();
                fileOutStream = new PrintStream(new FileOutputStream(outFile, appendOut));
                System.setOut(fileOutStream);
            }
            if (redirectErrFile != null) {
                File errFile = new File(redirectErrFile);
                File parent = errFile.getParentFile();
                if (parent != null && !parent.exists())
                    parent.mkdirs();
                fileErrStream = new PrintStream(new FileOutputStream(errFile, appendErr));
                System.setErr(fileErrStream);
            }

            executeBuiltin(command, cmdTokens);

        } catch (IOException e) {
            System.err.println(command + ": " + e.getMessage());
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
            if (fileOutStream != null)
                fileOutStream.close();
            if (fileErrStream != null)
                fileErrStream.close();
        }
    }

    private static boolean isBuiltinCommand(String cmd) {
        return cmd.equals("echo") || cmd.equals("pwd") || cmd.equals("cd")
                || cmd.equals("type") || cmd.equals("jobs");
    }

    private static void executeMixedPipeline(List<List<String>> pipelineStages) {
        byte[] pipeInput = null; // null only on the very first stage (means: inherit real stdin)

        for (int stageIdx = 0; stageIdx < pipelineStages.size(); stageIdx++) {
            boolean isFirstStage = (stageIdx == 0);
            boolean isLastStage = (stageIdx == pipelineStages.size() - 1);

            List<String> stageTokens = pipelineStages.get(stageIdx);
            List<String> cmdTokens = new ArrayList<>();
            String redirectOutFile = null;
            boolean appendOut = false;
            String redirectErrFile = null;
            boolean appendErr = false;

            for (int i = 0; i < stageTokens.size(); i++) {
                String t = stageTokens.get(i);
                if (t.equals(">") || t.equals("1>")) {
                    if (i + 1 < stageTokens.size()) {
                        redirectOutFile = stageTokens.get(++i);
                        appendOut = false;
                    }
                } else if (t.equals(">>") || t.equals("1>>")) {
                    if (i + 1 < stageTokens.size()) {
                        redirectOutFile = stageTokens.get(++i);
                        appendOut = true;
                    }
                } else if (t.equals("2>")) {
                    if (i + 1 < stageTokens.size()) {
                        redirectErrFile = stageTokens.get(++i);
                        appendErr = false;
                    }
                } else if (t.equals("2>>")) {
                    if (i + 1 < stageTokens.size()) {
                        redirectErrFile = stageTokens.get(++i);
                        appendErr = true;
                    }
                } else {
                    cmdTokens.add(t);
                }
            }

            if (cmdTokens.isEmpty())
                continue;

            String cmd = cmdTokens.get(0);

            if (isBuiltinCommand(cmd)) {
                pipeInput = runBuiltinInPipeline(cmd, cmdTokens, isLastStage,
                        redirectOutFile, appendOut, redirectErrFile, appendErr);
            } else {
                pipeInput = runExternalInPipeline(cmdTokens, isFirstStage, isLastStage, pipeInput,
                        redirectOutFile, appendOut, redirectErrFile, appendErr);
            }
        }
    }

    private static byte[] runBuiltinInPipeline(String cmd, List<String> cmdTokens, boolean isLastStage,
            String redirectOutFile, boolean appendOut, String redirectErrFile, boolean appendErr) {

        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        PrintStream newOut = originalOut;
        PrintStream newErr = originalErr;
        ByteArrayOutputStream captureBuffer = null;

        try {
            if (redirectOutFile != null) {
                File outFile = new File(redirectOutFile);
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists())
                    parent.mkdirs();
                newOut = new PrintStream(new FileOutputStream(outFile, appendOut));
            } else if (!isLastStage) {
                captureBuffer = new ByteArrayOutputStream();
                newOut = new PrintStream(captureBuffer);
            }
            // else: last stage, no redirect -> keep writing to the real terminal
            // (originalOut)

            if (redirectErrFile != null) {
                File errFile = new File(redirectErrFile);
                File parent = errFile.getParentFile();
                if (parent != null && !parent.exists())
                    parent.mkdirs();
                newErr = new PrintStream(new FileOutputStream(errFile, appendErr));
            }

            System.setOut(newOut);
            System.setErr(newErr);

            executeBuiltin(cmd, cmdTokens);

        } catch (IOException e) {
            System.err.println(cmd + ": " + e.getMessage());
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
            if (newOut != originalOut)
                newOut.close();
            if (newErr != originalErr)
                newErr.close();
        }

        return captureBuffer != null ? captureBuffer.toByteArray() : new byte[0];
    }

    private static byte[] runExternalInPipeline(List<String> cmdTokens, boolean isFirstStage, boolean isLastStage,
            byte[] pipeInput, String redirectOutFile, boolean appendOut, String redirectErrFile, boolean appendErr) {

        String resolvedPath = findInPath(cmdTokens.get(0));
        if (resolvedPath == null) {
            System.err.println(cmdTokens.get(0) + ": command not found");
            return new byte[0];
        }

        ProcessBuilder pb = new ProcessBuilder(cmdTokens);
        pb.directory(new File(System.getProperty("user.dir")));
        pb.environment().put("PATH", System.getenv("PATH"));

        boolean needsStdinPipe = !(isFirstStage && pipeInput == null);
        pb.redirectInput(needsStdinPipe ? ProcessBuilder.Redirect.PIPE : ProcessBuilder.Redirect.INHERIT);

        if (isLastStage) {
            if (redirectOutFile != null) {
                File outFile = new File(redirectOutFile);
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists())
                    parent.mkdirs();
                pb.redirectOutput(appendOut ? ProcessBuilder.Redirect.appendTo(outFile)
                        : ProcessBuilder.Redirect.to(outFile));
            } else {
                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            }
        } else {
            pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
        }

        if (redirectErrFile != null) {
            File errFile = new File(redirectErrFile);
            File parent = errFile.getParentFile();
            if (parent != null && !parent.exists())
                parent.mkdirs();
            pb.redirectError(appendErr ? ProcessBuilder.Redirect.appendTo(errFile)
                    : ProcessBuilder.Redirect.to(errFile));
        } else {
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        }

        try {
            Process process = pb.start();

            if (needsStdinPipe) {
                try (OutputStream os = process.getOutputStream()) {
                    if (pipeInput != null)
                        os.write(pipeInput);
                }
            }

            byte[] output = new byte[0];
            if (!isLastStage) {
                output = process.getInputStream().readAllBytes();
            }

            process.waitFor();
            return output;

        } catch (IOException | InterruptedException e) {
            System.err.println("Pipeline execution failed: " + e.getMessage());
            return new byte[0];
        }
    }

    private static void executeBuiltin(String command, List<String> commandTokens) {
        if (command.equals("echo")) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < commandTokens.size(); i++) {
                sb.append(commandTokens.get(i));
                if (i < commandTokens.size() - 1)
                    sb.append(" ");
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
                if (i == size - 1)
                    marker = '+';
                else if (i == size - 2)
                    marker = '-';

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
                if (homeDir != null)
                    targetPath = homeDir;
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
            if (commandToCheck.equals("echo") || commandToCheck.equals("exit") || commandToCheck.equals("type")
                    || commandToCheck.equals("pwd") || commandToCheck.equals("cd") || commandToCheck.equals("jobs")) {
                System.out.println(commandToCheck + " is a shell builtin");
            } else {
                String fullPath = findInPath(commandToCheck);
                if (fullPath != null)
                    System.out.println(commandToCheck + " is " + fullPath);
                else
                    System.out.println(commandToCheck + ": not found");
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
                } else
                    currentToken.append(c);
            } else if (inDoubleQuotes) {
                if (c == '\\') {
                    if (i + 1 < input.length()) {
                        char next = input.charAt(i + 1);
                        if (next == '"' || next == '\\' || next == '$' || next == '`') {
                            currentToken.append(next);
                            i++;
                        } else
                            currentToken.append(c);
                    } else
                        currentToken.append(c);
                } else if (c == '"') {
                    inDoubleQuotes = false;
                    hasChars = true;
                } else
                    currentToken.append(c);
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
        if (command.contains("/")) {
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