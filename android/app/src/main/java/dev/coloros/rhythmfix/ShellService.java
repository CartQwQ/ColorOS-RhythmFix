package dev.coloros.rhythmfix;

import android.os.RemoteException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 运行在 Shizuku UID 2000 (shell) 进程中的极简命令执行服务。
 */
public class ShellService extends IShellService.Stub {

    public ShellService() {
        // Shizuku UserService 需要无参构造函数
    }

    @Override
    public String exec(String cmd) throws RemoteException {
        Process process = null;
        try {
            process = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
            String output = readFully(process.getInputStream());
            process.waitFor();
            return output;
        } catch (IOException | InterruptedException e) {
            return "";
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    @Override
    public void destroy() {
        System.exit(0);
    }

    private static String readFully(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int len;
        while ((len = in.read(buf)) != -1) {
            out.write(buf, 0, len);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
