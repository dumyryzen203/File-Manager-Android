package id.animasiid.filebebas;

// Layanan yang berjalan sebagai shell (uid 2000) lewat Shizuku, tanpa root.
// Semua operasi file di folder terbatas (Android/data, Android/obb) lewat sini.
interface IFileService {
    String whoami() = 1;
    // Tiap baris: isDir(1/0) \t ukuran \t waktuUbah \t nama
    String[] list(String path) = 2;
    // "exists,isDir,ukuran,waktuUbah,bisaBaca,bisaTulis" atau null bila tidak ada
    String stat(String path) = 3;
    boolean mkdir(String path) = 4;
    boolean createFile(String path, String content) = 5;
    boolean rename(String from, String to) = 6;
    boolean deletePath(String path) = 7;
    boolean copyPath(String from, String to) = 8;
    boolean movePath(String from, String to) = 9;
    byte[] readFile(String path, int maxBytes) = 10;
    boolean writeFile(String path, in byte[] data) = 11;
    // Kode khusus Shizuku untuk menghentikan UserService
    void destroy() = 16777114;
}
