package asia.buildtheearth.asean.discord.plotsystem.core.system;

import asia.buildtheearth.asean.discord.plotsystem.ConfigPaths;
import asia.buildtheearth.asean.discord.plotsystem.DiscordPS;
import asia.buildtheearth.asean.discord.plotsystem.core.database.ThreadStatus;
import asia.buildtheearth.asean.discord.plotsystem.core.system.io.lang.Format;
import asia.buildtheearth.asean.discord.plotsystem.core.system.io.lang.Notification.Config;
import asia.buildtheearth.asean.discord.plotsystem.core.system.io.lang.Notification.PlotMessage;
import asia.buildtheearth.asean.discord.plotsystem.test.mock.MockPluginServer;
import github.scarsz.discordsrv.DiscordSRV;
import github.scarsz.discordsrv.dependencies.jda.api.interactions.components.ActionRow;
import github.scarsz.discordsrv.dependencies.jda.api.interactions.components.Button;
import github.scarsz.discordsrv.dependencies.jda.api.interactions.components.ButtonStyle;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.List;
import java.util.function.Function;

class PlotStarterPostTest implements MockPluginServer {

    private DiscordPS plugin;

    @Override
    public void onServerStarted(ServerMock server, DiscordSRV discordSRV, DiscordPS plugin) {
        this.plugin = plugin;
    }

    @Test
    void statusEmbedIsDisabledByDefault() {
        Assertions.assertFalse(plugin.getConfig().getBoolean(ConfigPaths.PLOT_KEEP_STATUS_EMBED, true));
    }

    @Test
    void approvedStarterPostHasFeedbackHelpAndInfoButtons() {
        PlotSystemWebhook webhook = new PlotSystemWebhook(plugin, null);
        List<ActionRow> rows = webhook.createInitialInteraction(17, 19, ThreadStatus.approved, null);

        Assertions.assertNotNull(rows);
        List<Button> buttons = rows.getFirst().getButtons();
        Assertions.assertEquals(3, buttons.size());
        Assertions.assertEquals("View Feedback", buttons.get(0).getLabel());
        Assertions.assertEquals("Help", buttons.get(1).getLabel());
        Assertions.assertEquals("Info", buttons.get(2).getLabel());
        Assertions.assertEquals(ButtonStyle.LINK, buttons.get(2).getStyle());
    }

    @Test
    void submittedNotificationFormatsOwnerMentionInEmbedAndMessageContent() {
        Assertions.assertArrayEquals(
            new String[] {Format.THREAD_ID, Format.PLOT_ID, Format.TIMESTAMP, Format.OWNER},
            PlotMessage.PLOT_SUBMITTED.getLangArgs()
        );

        Function<String, String> formatter = text -> text
            .replace(Format.THREAD_ID, "123")
            .replace(Format.PLOT_ID, "17")
            .replace(Format.TIMESTAMP, "456")
            .replace(Format.OWNER, "<@789>");
        String description = DiscordPS.getSystemLang()
            .getEmbedBuilder(PlotMessage.PLOT_SUBMITTED, formatter, formatter)
            .build()
            .getDescription();

        Assertions.assertTrue(description.contains("<@789>"));
        Assertions.assertEquals(
            "<@789>",
            Notification.prepareContent(
                Config.ENABLED,
                null,
                "<@789>"
            )
        );
        Assertions.assertEquals(
            "<@789>\n<@&456>",
            Notification.prepareContent(Config.WITH_CONTENT, "<@&456>", "<@789>")
        );
    }
}