package com.example.budsai.core.system;

/**
 * Minimal AIDL UserService interface bound via official Shizuku.bindUserService(...)
 * running as shell UID 2000. Strictly executes only pre-whitelisted commands.
 */
interface IShizukuShellService {
    void destroy() = 16777114;
    int executeWhitelisted(in String[] commandArgs, String callerPackage) = 1;
    int getServiceUid() = 2;
}
