import java.io.*;
import java.net.*;
import java.nio.channels.*;

public class Server_main {
    public static void main(String[] args) {
        final int PORT = 20000;
        final String SERVER_FOLDER_PATH = "ServerFile";

        System.out.println("Server is Starting. . . . .");

        // สร้างโฟลเดอร์ ServerFile ถ้ายังไม่มี
        File serverFolder = new File(SERVER_FOLDER_PATH);
        if (!serverFolder.exists()) {
            serverFolder.mkdirs();
        }

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            System.out.println("Waiting for port :" + PORT);
            while (true) {
                if (serverSocket.isClosed()) {
                    break;
                }
                Socket clientSocket = serverSocket.accept();
                System.out.println("New Client is Connected: " + clientSocket);

                new ClientHandler(clientSocket, SERVER_FOLDER_PATH, PORT).start();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}

// ====================== ClientHandler ======================
class ClientHandler extends Thread {
    static final int ZERO_COPY_PORT = 30000;
    static final int MULTI_THREAD_COUNT = 10;
    static final int SINGLE_THREAD_BUFFER_SIZE = 1024 * 32; // 32KB
    static final int MULTI_THREAD_BUFFER_SIZE = 4096;       // 4KB

    private Socket clientSocket;
    private String serverFolderPath;
    private int basePort;
    private File folder;

    public ClientHandler(Socket clientSocket, String serverFolderPath, int port) throws IOException {
        this.clientSocket = clientSocket;
        this.serverFolderPath = serverFolderPath;
        this.folder = new File(serverFolderPath);
        this.basePort = port;
    }

    @Override
    public void run() {
        try (
            InputStream inputStream = clientSocket.getInputStream();
            OutputStream outputStream = clientSocket.getOutputStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream));
            Socket clientSocketToClose = this.clientSocket
        ) {
            sendMessageToClient(outputStream, "list: list all file\nload: load file\nexit: disconnect\n");
            sendMessageToClient(outputStream, "Enter you command:\n");

            String clientOption;
            while (!clientSocketToClose.isClosed() && (clientOption = reader.readLine()) != null) {

                System.out.println("Server received: " + clientOption);

                switch (clientOption.toLowerCase()) {
                    case "list":
                        sendMessageToClient(outputStream, getFileListString());
                        break;

                    case "load":
                        handleLoadFile(reader, outputStream);
                        break;

                    case "exit":
                        clientSocketToClose.close();
                        break;

                    default:
                        sendMessageToClient(outputStream, "Wrong command.\n");
                        break;
                }
            }
        } catch (Exception e) {
            System.out.println("Client disconnected.");
            // e.printStackTrace(); // จะเปิดก็ได้ถ้าอยาก debug
        }
    }

    private void handleLoadFile(BufferedReader reader, OutputStream outputStream)
            throws IOException, InterruptedException {
        sendMessageToClient(outputStream,
                "Select Methods.\n1 - Singlethread\n2 - Multithread\n3 - ZeroCopy\n4 - Compare all\n");
        String clientMethod = reader.readLine();

        if (clientMethod == null)
            return;

        sendMessageToClient(outputStream, "Enter your file name: \n");
        String fileName = reader.readLine();

        if (fileName == null || !hasFile(fileName)) {
            sendMessageToClient(outputStream, "File not found.\n");
            return;
        }

        switch (clientMethod) {
            case "1":
                sendMessageToClient(outputStream, "server ready 1\n" + fileName + "\n");
                singleThreadSend(outputStream, fileName);
                break;
            case "2":
                sendMessageToClient(outputStream, "server ready 2\n" + fileName + "\n");
                multiThreadSend(outputStream, fileName);
                break;
            case "3":
                sendMessageToClient(outputStream, "server ready 3\n" + fileName + "\n");
                zeroCopySend(fileName);
                break;
            case "4":
                sendMessageToClient(outputStream, "server ready 4\n" + fileName + "\n");
                singleThreadSend(outputStream, fileName);
                reader.readLine(); // clear 1
                multiThreadSend(outputStream, fileName);
                reader.readLine(); // clear 2
                zeroCopySend(fileName);
                break;
            default:
                sendMessageToClient(outputStream, "Invalid Method.\n");
                break;
        }
    }

    public void sendMessageToClient(OutputStream outputStream, String message) throws IOException {
        outputStream.write(message.getBytes());
        outputStream.flush();
    }

    public String getFileListString() {
        File[] allFiles = folder.listFiles();
        if (allFiles == null || allFiles.length == 0) {
            return "Folder is empty.\n";
        }

        StringBuilder allFilesName = new StringBuilder("---File list---\n");
        for (File file : allFiles) {
            double fileSize = file.length();
            String prefix = "B";
            if (fileSize > 1000000) {
                prefix = "MB";
                fileSize = fileSize / (1024 * 1024);
            } else if (fileSize > 1000) {
                prefix = "KB";
                fileSize = fileSize / 1024;
            }
            allFilesName.append(file.getName())
                    .append("  [")
                    .append(String.format("%.1f", fileSize))
                    .append(" ")
                    .append(prefix)
                    .append("]\n");
        }
        allFilesName.append("---------------\n");
        return allFilesName.toString();
    }

    public boolean hasFile(String filename) {
        File[] allFiles = folder.listFiles();
        if (allFiles == null)
            return false;

        for (File file : allFiles) {
            if (filename.equals(file.getName())) {
                return true;
            }
        }
        return false;
    }

    public void zeroCopySend(String filename) {
        String filePath = serverFolderPath + "/" + filename;

        try (
            FileInputStream fileInputStream = new FileInputStream(filePath);
            FileChannel fileChannel = fileInputStream.getChannel();
            ServerSocketChannel serverSocketChannel = ServerSocketChannel.open()
        ) {
            serverSocketChannel.bind(new InetSocketAddress(ZERO_COPY_PORT));

            try (SocketChannel socketChannel = serverSocketChannel.accept()) {

                long pos = 0;
                long size = fileChannel.size();
                while (pos < size) {
                    pos += fileChannel.transferTo(pos, size - pos, socketChannel);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void singleThreadSend(OutputStream outputStream, String filename)
            throws InterruptedException, IOException {
        String filePath = serverFolderPath + "/" + filename;

        try (FileInputStream fileInputStream = new FileInputStream(filePath)) {
            byte[] buffer = new byte[SINGLE_THREAD_BUFFER_SIZE];
            int bytesRead;

            File file = new File(filePath);
            sendMessageToClient(outputStream, file.length() + "\n");

            Thread.sleep(200); // กัน client ยังไม่ได้อ่าน length

            while ((bytesRead = fileInputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, bytesRead);
            }
            outputStream.flush();

        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void multiThreadSend(OutputStream outputStream, String filename)
            throws IOException, InterruptedException {
        String filePath = serverFolderPath + "/" + filename;

        File file = new File(filePath);
        sendMessageToClient(outputStream, file.length() + "\n");

        long chunkSize = file.length() / MULTI_THREAD_COUNT;
        TransferThread[] transferThreads = new TransferThread[MULTI_THREAD_COUNT];

        for (int i = 0; i < MULTI_THREAD_COUNT; i++) {
            long start = i * chunkSize;
            long end;
            if (i == MULTI_THREAD_COUNT - 1) {
                end = file.length();
            } else {
                end = start + chunkSize;
            }
            transferThreads[i] = new TransferThread(basePort + i + 1, start, end, filePath);
            transferThreads[i].start();
        }

        sendMessageToClient(outputStream, "Threads are all set.\n");

        for (TransferThread thread : transferThreads) {
            thread.join();
        }
    }
}

// ====================== TransferThread ======================
class TransferThread extends Thread {
    private int port;
    private long start, end;
    private String filePath;

    public TransferThread(int port, long start, long end, String filePath) {
        this.port = port;
        this.start = start;
        this.end = end;
        this.filePath = filePath;
    }

    @Override
    public void run() {
        try (
            ServerSocket serverSocket = new ServerSocket(port);
            Socket socket = serverSocket.accept();
            OutputStream outputStream = socket.getOutputStream();
            FileInputStream fileInputStream = new FileInputStream(filePath)
        ) {
            fileInputStream.skip(start);

            byte[] buffer = new byte[ClientHandler.MULTI_THREAD_BUFFER_SIZE];
            long totalRead = end - start;
            int byteRead;

            while (totalRead > 0) {
                int toRead = (int) Math.min(buffer.length, totalRead);
                byteRead = fileInputStream.read(buffer, 0, toRead);

                if (byteRead == -1) {
                    break;
                }

                outputStream.write(buffer, 0, byteRead);
                totalRead -= byteRead;
            }
            outputStream.flush();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
