import java.util.Scanner;
import java.io.*;
import java.net.*;
import java.nio.channels.*;

public class Client_main {
    public static void main(String[] args) {
        final String SERVER_DESTINATION = "192.168.1.173"; // เปลี่ยน IP ตรงนี้ให้ตรงกับ Server
        final String CLIENT_FILE_PATH = "ClientFile";
        final int PORT = 20000;

        // สร้างโฟลเดอร์ ClientFile ถ้ายังไม่มี
        File clientFolder = new File(CLIENT_FILE_PATH);
        if (!clientFolder.exists()) {
            clientFolder.mkdirs();
        }

        try {
            Socket socket = new Socket(SERVER_DESTINATION, PORT);
            System.out.println("Server is connected.");
            System.out.println("-----------------------------------------------");
            System.out.println("  ____                 _      _     __ _                                     \n" + //
                                "  / ___| ___   ___   __| |    / \\   / _| |_ ___ _ __ _ __   ___   ___  _ __   \n" + //
                                " | |  _ / _ \\ / _ \\ / _` |   / _ \\ | |_| __/ _ \\ '__| '_ \\ / _ \\ / _ \\| '_ \\  \n" + //
                                " | |_| | (_) | (_) | (_| |  / ___ \\|  _| ||  __/ |  | | | | (_) | (_) | | | | \n" + //
                                "  \\____|\\___/ \\___/ \\__,_| /_/   \\_\\_|  \\__\\___|_|  |_| |_|\\___/ \\___/|_| |_| \n" + //
                                "                                                                              ");
            System.out.println("  ____         ____  _           _    \n" + //
                                " |  _ \\ _ __  / ___|(_)_ __ __ _| | __\n" + //
                                " | | | | '__| \\___ \\| | '__/ _` | |/ /\n" + //
                                " | |_| | |_    ___) | | | | (_| |   < \n" + //
                                " |____/|_(_)  |____/|_|_|  \\__,_|_|\\_\\\n" + //
                                "                                      ");
            System.out.println("-----------------------------------------------");

            new ClientSideHandler(socket, CLIENT_FILE_PATH, PORT, SERVER_DESTINATION).start();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}

// ====================== ClientSideHandler ======================
class ClientSideHandler extends Thread {
    static final int ZERO_COPY_PORT = 30000;
    static final int MULTI_THREAD_COUNT = 10;
    static final int SINGLE_THREAD_BUFFER_SIZE = 1024; // 1KB
    static final int MULTI_THREAD_BUFFER_SIZE = 4096;  // 4KB

    private Socket socket;
    private String clientFilePath;
    private String serverDestination;
    private int basePort;

    public ClientSideHandler(Socket socket, String clientFilePath, int port, String serverDestination)
            throws Exception {
        this.socket = socket;
        this.clientFilePath = clientFilePath;
        this.serverDestination = serverDestination;
        this.basePort = port;

        // เผื่อไว้ สร้างโฟลเดอร์ clientFilePath อีกรอบ
        File folder = new File(clientFilePath);
        if (!folder.exists()) {
            folder.mkdirs();
        }
    }

    @Override
    public void run() {
        String receiveMessage;

        try (
            InputStream inputStream = socket.getInputStream();
            OutputStream outputStream = socket.getOutputStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream));
            Scanner scan = new Scanner(System.in);
            Socket socketToClose = this.socket
        ) {
            // อ่านข้อความต้อนรับที่ server ส่งมา (list + prompt แรก)
            while (reader.ready()) {
                String line = reader.readLine();
                if (line == null) break;
                System.out.println(line);
            }

            while (true) {
                String command = scan.nextLine().trim();

                if (command.equalsIgnoreCase("exit")) {
                    sendMessageToServer(outputStream, command + "\n");
                    break;
                }

                // ส่งคำสั่งไปที่ server
                sendMessageToServer(outputStream, command + "\n");

                // อ่านบรรทัดแรกของ response แบบ blocking
                receiveMessage = reader.readLine();
                if (receiveMessage == null) {
                    System.out.println("Server closed connection.");
                    break;
                }
                handleServerLine(receiveMessage, reader, inputStream, outputStream);

                // อ่านบรรทัดที่เหลือที่ยังค้างอยู่ใน buffer (ถ้ามี)
                while (reader.ready()) {
                    receiveMessage = reader.readLine();
                    if (receiveMessage == null) break;
                    handleServerLine(receiveMessage, reader, inputStream, outputStream);
                }
            }

        } catch (Exception e) {
            System.out.println("Disconnected from server.");
            e.printStackTrace();
        }
    }

    // จัดการแต่ละบรรทัดที่มาจาก server
    private void handleServerLine(String receiveMessage,
                                  BufferedReader reader,
                                  InputStream inputStream,
                                  OutputStream outputStream) throws IOException, InterruptedException {
        if (receiveMessage == null) return;

        String trimmed = receiveMessage.trim();

        // debug ดูได้ว่ามาจาก server ว่าอะไร
        // System.out.println("[DEBUG from server] " + trimmed);

        switch (trimmed) {
            case "server ready 1":
                System.out.println(trimmed);
                handleSingleThreadReceive(reader, inputStream);
                break;
            case "server ready 2":
                System.out.println(trimmed);
                handleMultiThreadReceive(reader);
                break;
            case "server ready 3":
                System.out.println(trimmed);
                handleZeroCopyReceive(reader);
                break;
            case "server ready 4":
                System.out.println(trimmed);
                handleTestAllReceive(reader, inputStream, outputStream);
                break;
            default:
                // ข้อความทั่วไป เช่น list, prompt, error
                System.out.println(receiveMessage);
                break;
        }
    }

    private void handleSingleThreadReceive(BufferedReader reader, InputStream inputStream) throws IOException {
        String fileNameFromServer = reader.readLine();
        long start = System.currentTimeMillis();
        singleThreadReceiveFile(inputStream, reader,
                clientFilePath + File.separator + fileNameFromServer);
        long end = System.currentTimeMillis();
        System.out.println("Time Used: " + (end - start) + " ms.");
    }

    private void handleMultiThreadReceive(BufferedReader reader) throws IOException, InterruptedException {
        String fileNameFromServer = reader.readLine();
        long start = System.currentTimeMillis();
        multiThreadReceiveFile(reader,
                clientFilePath + File.separator + fileNameFromServer);
        long end = System.currentTimeMillis();
        System.out.println("Time Used: " + (end - start) + " ms.");
    }

    private void handleZeroCopyReceive(BufferedReader reader) throws IOException, InterruptedException {
        String fileNameFromServer = reader.readLine();
        Thread.sleep(5);
        long start = System.currentTimeMillis();
        zeroCopyReceiveFile(clientFilePath + File.separator + fileNameFromServer);
        long end = System.currentTimeMillis();
        System.out.println("Time Used: " + (end - start) + " ms.");
    }

    private void handleTestAllReceive(BufferedReader reader, InputStream inputStream, OutputStream outputStream)
            throws IOException, InterruptedException {
        String fileNameFromServer = reader.readLine();
        long[] allTime = new long[3];

        allTime[0] = System.currentTimeMillis();
        singleThreadReceiveFile(inputStream, reader,
                clientFilePath + File.separator + "Single-thread-" + fileNameFromServer);
        allTime[0] = System.currentTimeMillis() - allTime[0];
        sendMessageToServer(outputStream, "clear 1\n");

        allTime[1] = System.currentTimeMillis();
        multiThreadReceiveFile(reader,
                clientFilePath + File.separator + "Multithread-" + fileNameFromServer);
        allTime[1] = System.currentTimeMillis() - allTime[1];
        sendMessageToServer(outputStream, "clear 2\n");

        Thread.sleep(5);
        allTime[2] = System.currentTimeMillis();
        zeroCopyReceiveFile(
                clientFilePath + File.separator + "ZeroCopy-" + fileNameFromServer);
        allTime[2] = System.currentTimeMillis() - allTime[2];

        System.out.println("\n\n\nTime used");
        System.out.println("Single-Thread: " + (allTime[0] / 1000.0) + " seconds");
        System.out.println("Multithread: " + (allTime[1] / 1000.0) + " seconds");
        System.out.println("ZeroCopy: " + (allTime[2] / 1000.0) + " seconds");
    }

    public void sendMessageToServer(OutputStream outputStream, String message) throws IOException {
        outputStream.write(message.getBytes());
        outputStream.flush();
    }

    public void zeroCopyReceiveFile(String saveFileName) throws IOException {
        File file = new File(saveFileName);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        file.createNewFile();

        try (
            SocketChannel socketChannel = SocketChannel.open();
            RandomAccessFile randomAccessFile = new RandomAccessFile(saveFileName, "rw");
            FileChannel fileChannel = randomAccessFile.getChannel()
        ) {
            socketChannel.connect(new InetSocketAddress(serverDestination, ZERO_COPY_PORT));

            long pos = 0;
            long byteToRead;
            while (true) {
                byteToRead = fileChannel.transferFrom(socketChannel, pos, Long.MAX_VALUE);
                if (byteToRead == 0 && pos > 0) {
                    break;
                }
                pos += byteToRead;
            }
            System.out.println("Transfer using ZeroCopy Complete");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void singleThreadReceiveFile(InputStream inputStream, BufferedReader reader, String saveFileName)
            throws IOException {
        File file = new File(saveFileName);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        file.createNewFile();

        try (FileOutputStream fileOutputStream = new FileOutputStream(saveFileName)) {

            byte[] buffer = new byte[SINGLE_THREAD_BUFFER_SIZE];
            int bytesRead;

            long length = Long.parseLong(reader.readLine().trim());
            long currentLength = 0;

            while (currentLength < length) {
                int toRead = (int) Math.min(buffer.length, length - currentLength);
                bytesRead = inputStream.read(buffer, 0, toRead);

                if (bytesRead <= 0) {
                    break;
                }

                fileOutputStream.write(buffer, 0, bytesRead);
                currentLength += bytesRead;
            }
            System.out.println("Transfer using Single-thread Complete");

        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void multiThreadReceiveFile(BufferedReader reader, String saveFileName)
            throws IOException, InterruptedException {
        File file = new File(saveFileName);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        file.createNewFile();

        long length = Long.parseLong(reader.readLine().trim());

        long chunkSize = length / MULTI_THREAD_COUNT;
        ReceiveThread[] receiveThreads = new ReceiveThread[MULTI_THREAD_COUNT];

        for (int i = 0; i < MULTI_THREAD_COUNT; i++) {
            long start = i * chunkSize;
            long end;
            if (i == MULTI_THREAD_COUNT - 1) {
                end = length;
            } else {
                end = start + chunkSize;
            }
            receiveThreads[i] = new ReceiveThread(basePort + i + 1, start, end, saveFileName, serverDestination);
        }

        String dummy = reader.readLine(); // "Threads are all set."
        System.out.println(dummy);

        for (int i = 0; i < MULTI_THREAD_COUNT; i++) {
            receiveThreads[i].start();
        }

        for (ReceiveThread thread : receiveThreads) {
            thread.join();
        }

        System.out.println("Transfer using Multithread Complete");
    }
}

// ====================== ReceiveThread ======================
class ReceiveThread extends Thread {
    private int port;
    private long start, end;
    private String filePath, serverDestination;

    public ReceiveThread(int port, long start, long end, String filePath, String serverDestination) throws IOException {
        this.port = port;
        this.start = start;
        this.end = end;
        this.filePath = filePath;
        this.serverDestination = serverDestination;
    }

    @Override
    public void run() {
        try (
            Socket socket = new Socket(this.serverDestination, this.port);
            InputStream inputStream = socket.getInputStream();
            RandomAccessFile randomAccessFile = new RandomAccessFile(filePath, "rw")
        ) {
            randomAccessFile.seek(start);

            byte[] buffer = new byte[ClientSideHandler.MULTI_THREAD_BUFFER_SIZE];
            long totalRead = end - start;
            int bytesRead;

            while (totalRead > 0) {
                int toRead = (int) Math.min(buffer.length, totalRead);
                bytesRead = inputStream.read(buffer, 0, toRead);

                if (bytesRead == -1) {
                    break;
                }

                randomAccessFile.write(buffer, 0, bytesRead);
                totalRead -= bytesRead;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
