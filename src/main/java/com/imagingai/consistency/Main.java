package com.imagingai.consistency;

import com.imagingai.consistency.cli.RunCommand;

/** 进程入口。 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        System.exit(RunCommand.execute(args, System.out));
    }
}
