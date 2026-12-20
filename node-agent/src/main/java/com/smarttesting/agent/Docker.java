package com.smarttesting.agent;

import java.util.List;

/** agent 用到的 Docker 能力（便于单测注入假实现） */
public interface Docker {

    /** Docker 守护进程版本，用于心跳上报 */
    String version();

    /** 执行 docker run，返回容器 ID */
    String run(List<String> args);

    boolean isRunning(String container);

    int exitCode(String container);

    String logsTail(String container, int lines);

    void stop(String container);

    void remove(String container);

    /** 带作业标签的容器：每项为 "容器名|状态" */
    List<String> listLabeled();

    /** 本地镜像，每项为 "仓库:标签" */
    List<String> listImages();
}
