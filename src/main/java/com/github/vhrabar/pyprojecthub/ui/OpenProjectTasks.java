package com.github.vhrabar.pyprojecthub.ui;

import com.intellij.ide.impl.OpenProjectTask;
import com.intellij.ide.impl.OpenProjectTaskKt;
import com.intellij.openapi.project.Project;
import kotlin.Unit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Creates {@link OpenProjectTask}.
 */
final class OpenProjectTasks {
    private OpenProjectTasks() {
    }

    static @NotNull OpenProjectTask newWindow() {
        return OpenProjectTaskKt.OpenProjectTask(builder -> {
            builder.setForceOpenInNewFrame(true);
            return Unit.INSTANCE;
        });
    }

    static @NotNull OpenProjectTask replacing(@Nullable Project current) {
        if (current == null) return newWindow();
        return OpenProjectTaskKt.OpenProjectTask(builder -> {
            builder.setForceReuseFrame(true);
            builder.setProjectToClose(current);
            return Unit.INSTANCE;
        });
    }
}
