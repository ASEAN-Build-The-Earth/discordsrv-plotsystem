package asia.buildtheearth.asean.discord.plotsystem.core.system.io.lang;

import asia.buildtheearth.asean.discord.plotsystem.core.system.events.PlotSystemEvents.NotificationType;
import com.alpsbte.plotsystem.api.model.PlotAbandonReason;
import asia.buildtheearth.asean.discord.plotsystem.core.system.io.NotificationLang;
import asia.buildtheearth.asean.discord.plotsystem.core.system.io.SystemLang;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.Color;
import java.util.Optional;

import static asia.buildtheearth.asean.discord.plotsystem.Constants.RED;
import static asia.buildtheearth.asean.discord.plotsystem.Constants.GREEN;
import static asia.buildtheearth.asean.discord.plotsystem.Constants.BLUE;
import static asia.buildtheearth.asean.discord.plotsystem.Constants.PURPLE;
import static asia.buildtheearth.asean.discord.plotsystem.Constants.YELLOW;
import static asia.buildtheearth.asean.discord.plotsystem.Constants.ORANGE;
import static asia.buildtheearth.asean.discord.plotsystem.core.system.io.lang.Format.*;

/**
 * Language for System-Related notification messages.
 */
public class Notification {

    public static final SystemLang SYSTEM_ERROR = () -> LangPaths.SYSTEM_NOTIFICATION + "system-error.error-title";

    public static final SystemLang LABEL_ERROR = () -> LangPaths.SYSTEM_NOTIFICATION + "system-error.error-label";

    public sealed interface PluginNotification extends NotificationLang permits PluginMessage { }

    public sealed interface PlotNotification extends NotificationLang permits PlotMessage, CommandNotification {
        /**
         * Get the formatter tokens available in this message
         *
         * @return Message's {@link Format} arguments if exist
         */
        @NotNull String[] getLangArgs();
    }

    public sealed interface CommandNotification extends PlotNotification permits CommandMessage { }

    public sealed interface ErrorNotification extends NotificationLang permits ErrorMessage {
        /**
         * Get the formatter tokens available in this message
         *
         * @return Optional of a language {@link Format} arguments if exist
         */
        @NotNull Optional<String[]> getOptLangArgs();
    }

    public enum Config { DISABLED, ENABLED, WITH_CONTENT }

    public enum PluginMessage implements PluginNotification {
        PLUGIN_STARTED(GREEN, "plugin-started"),
        PLUGIN_STOPPING_GRACEFUL(ORANGE, "plugin-stopping-graceful"),
        PLUGIN_STOPPING_ON_ERROR(RED, "plugin-stopping-on-error"),
        PLUGIN_UPDATE_AVAILABLE(BLUE, "plugin-update.available"),
        PLUGIN_UPDATE_EXCEPTION(RED, "plugin-update.exception"),
        PLUGIN_UPDATE_UP_TO_DATE(GREEN, "plugin-update.up-to-date");

        private final @NotNull String path;
        private final @NotNull Color accentColor;

        PluginMessage(@NotNull Color accentColor, @NotNull String path) {
            this.accentColor = accentColor;
            this.path = path;
        }

        /** {@inheritDoc} */
        @Override
        @Contract(pure = true)
        public @NotNull String getKey() {
            return LangPaths.SYSTEM_NOTIFICATION + this.path;
        }

        /** {@inheritDoc} */
        @Override
        @Contract(pure = true)
        public @NotNull Color getAccentColor() {
            return this.accentColor;
        }
    }

    public enum CommandMessage implements CommandNotification {
        PLOT_FETCH(BLUE, "plot-commands.plot-control-fetch", LABEL, USER_ID, PLOT_ID),
        PLOT_DELETE(RED, "plot-commands.plot-control-delete", MESSAGE_ID, THREAD_ID, USER_ID),
        PLOT_ARCHIVE(BLUE, "plot-commands.plot-control-archive", PLOT_ID, USER_ID, THREAD_ID),
        PLOT_SHOWCASE(GREEN, "plot-commands.plot-control-showcase", USER_ID, THREAD_ID),
        PLOT_REVIEW_EDIT(GREEN, "plot-commands.plot-review-edit", PLOT_ID, USER_ID, THREAD_ID),
        PLOT_REVIEW_SEND(GREEN, "plot-commands.plot-review-send", PLOT_ID, USER_ID, THREAD_ID);

        private final @NotNull String path;
        private final @NotNull Color accentColor;
        private final @NotNull String[] langArgs;

        CommandMessage(@NotNull Color accentColor, @NotNull String path, @NotNull String... args) {
            this.accentColor = accentColor;
            this.path = path;
            this.langArgs = args;
        }

        /** {@inheritDoc} */
        @Override
        @Contract(pure = true)
        public @NotNull String getKey() {
            return LangPaths.SYSTEM_NOTIFICATION + this.path;
        }

        /** {@inheritDoc} */
        @Override
        @Contract(pure = true)
        public @NotNull Color getAccentColor() {
            return this.accentColor;
        }


        /** {@inheritDoc} */
        @Override
        @Contract(pure = true)
        public @NotNull String[] getLangArgs() {
            return this.langArgs;
        }
    }

    public enum PlotMessage implements PlotNotification {
        PLOT_CREATED(OWNER, GREEN, "plot-status.plot-created"),
        PLOT_SUBMITTED(YELLOW, "plot-status.plot-submitted", TIMESTAMP, OWNER),
        PLOT_APPROVED(GREEN, "plot-status.plot-approved"),
        PLOT_REJECTED(OWNER, RED, "plot-status.plot-rejected"),
        PLOT_ARCHIVE(BLUE, "plot-status.plot-archived"),
        PLOT_INACTIVE_ABANDONED(PURPLE, "plot-status.plot-abandoned", ".inactive"),
        PLOT_MANUALLY_ABANDONED(PURPLE, "plot-status.plot-abandoned", ".manually"),
        PLOT_COMMANDS_ABANDONED(PURPLE, "plot-status.plot-abandoned", ".commands"),
        PLOT_SYSTEM_ABANDONED(PURPLE, "plot-status.plot-abandoned", ".system");

        private @Nullable String path = null;
        private final @NotNull String parent;
        private final @NotNull Color accentColor;
        private final @NotNull String[] langArgs;

        PlotMessage(@NotNull Color accentColor, @NotNull String parent) {
            this.accentColor = accentColor;
            this.parent = parent;
            this.langArgs = new String[] { THREAD_ID, PLOT_ID };
        }

        PlotMessage(@NotNull String format, @NotNull Color accentColor, @NotNull String parent) {
            this.accentColor = accentColor;
            this.parent = parent;
            this.langArgs = new String[] { THREAD_ID, PLOT_ID, format };
        }

        PlotMessage( @NotNull Color accentColor, @NotNull String parent, @NotNull String path) {
            this.accentColor = accentColor;
            this.parent = parent;
            this.path = path;
            this.langArgs = new String[] { THREAD_ID, PLOT_ID };
        }

        PlotMessage(@NotNull Color accentColor,
                    @NotNull String parent,
                    @NotNull String firstFormat,
                    @NotNull String secondFormat) {
            this.accentColor = accentColor;
            this.parent = parent;
            this.langArgs = new String[] { THREAD_ID, PLOT_ID, firstFormat, secondFormat };
        }

        /**
         * Get the abandon message for each Plot-System abandon reason.
         *
         * @param reason The Plot-System abandon reason
         * @return An enum definition for {@link NotificationLang}
         */
        public static PlotMessage getAbandonMessage(PlotAbandonReason reason) {
            return switch (reason) {
                case INACTIVITY -> PLOT_INACTIVE_ABANDONED;
                case MANUAL -> PLOT_MANUALLY_ABANDONED;
                case COMMAND -> PLOT_COMMANDS_ABANDONED;
                case null, default -> PLOT_SYSTEM_ABANDONED;
            };
        }

        /**
         * Get the general plot message for each notification type.
         *
         * @param type The notification type to map to a message
         * @return An enum definition for {@link NotificationLang}
         */
        public static PlotMessage getPlotMessage(NotificationType type) {
            return switch (type) {
                case ON_CREATED -> PLOT_CREATED;
                case ON_SUBMITTED -> PLOT_SUBMITTED;
                case ON_APPROVED -> PLOT_APPROVED;
                case ON_REJECTED -> PLOT_REJECTED;
                case null, default -> throw new IllegalArgumentException("Invalid notification type");
            };
        }

        /** {@inheritDoc} */
        @Override
        @Contract(pure = true)
        public @NotNull String getKey() {
            return (this.path != null)
                ? LangPaths.SYSTEM_NOTIFICATION + this.parent + this.path
                : LangPaths.SYSTEM_NOTIFICATION + this.parent;
        }

        /** {@inheritDoc} */
        @Override
        public @NotNull String getConfig() {
            return LangPaths.SYSTEM_NOTIFICATION + this.parent;
        }

        /** {@inheritDoc} */
        @Override
        @Contract(pure = true)
        public @NotNull Color getAccentColor() {
            return this.accentColor;
        }

        /** {@inheritDoc} */
        @Override
        @Contract(pure = true)
        public @NotNull String[] getLangArgs() {
            return this.langArgs;
        }
    }

    public enum ErrorMessage implements ErrorNotification {
        // Expected Errors
        PLOT_CREATE_EXCEPTION("system-error.plot-create-exception", PLOT_ID),
        PLOT_UPDATE_EXCEPTION("system-error.plot-update-exception", PLOT_ID, EVENT),
        PLOT_FEEDBACK_SQL_EXCEPTION("system-error.plot-feedback-sql-exception", PLOT_ID),
        PLOT_UPDATE_SQL_EXCEPTION("system-error.plot-update-sql-exception", PLOT_ID, EVENT),
        PLOT_REGISTER_ENTRY_EXCEPTION("system-error.plot-register-entry-exception", PLOT_ID),
        PLOT_FEEDBACK_GET_EXCEPTION("system-error.plot-feedback-get-exception", PLOT_ID, USER_ID),

        // Plot updating failures
        FAILED_ATTACH_BUTTON("system-error.failed-attach-button"),
        FAILED_THREAD_EDIT("system-error.failed-thread-edit"),
        FAILED_MESSAGE_EDIT("system-error.failed-message-edit"),
        FAILED_LAYOUT_EDIT("system-error.failed-layout-edit"),
        FAILED_EDIT_MEMBER("system-error.failed-edit-thread-member"),

        // Unknown Errors
        PLOT_UPDATE_UNKNOWN_EXCEPTION("system-error.plot-update-unknown-exception"),
        PLOT_CREATE_UNKNOWN_EXCEPTION("system-error.plot-create-unknown-exception"),
        PLOT_REGISTER_UNKNOWN_EXCEPTION("system-error.plot-register-unknown-exception"),
        PLOT_FEEDBACK_UNKNOWN_EXCEPTION("system-error.plot-feedback-unknown-exception");

        private final @NotNull String path;
        private final @Nullable String[] langArgs;

        ErrorMessage(@NotNull String path) {
            this.path = path;
            this.langArgs = null;
        }

        ErrorMessage(@NotNull String path, @NotNull String... langArgs) {
            this.path = path;
            this.langArgs = langArgs;
        }

        /** {@inheritDoc} */
        @Override
        @Contract(pure = true)
        public @NotNull String getKey() {
            return LangPaths.SYSTEM_NOTIFICATION + this.path;
        }

        /** {@inheritDoc} */
        @Override
        @Contract(pure = true)
        public @NotNull Color getAccentColor() {
            return RED;
        }

        /** {@inheritDoc} */
        @Override
        @Contract(pure = true)
        public @NotNull Optional<String[]> getOptLangArgs() {
            return Optional.ofNullable(this.langArgs);
        }
    }
}