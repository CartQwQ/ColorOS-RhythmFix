package dev.coloros.rhythmfix;

interface IShellService {
    String exec(String cmd) = 1;
    void destroy() = 16777114;
}
