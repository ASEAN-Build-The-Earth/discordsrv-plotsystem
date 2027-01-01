package asia.buildtheearth.asean.discord.plotsystem.core.system;

import asia.buildtheearth.asean.discord.components.PluginComponent;
import asia.buildtheearth.asean.discord.plotsystem.Constants;
import asia.buildtheearth.asean.discord.plotsystem.core.system.events.PlotSnapshotData;
import asia.buildtheearth.asean.discord.plotsystem.core.system.io.LanguageFile;
import asia.buildtheearth.asean.discord.plotsystem.core.system.io.lang.Format;
import github.scarsz.discordsrv.dependencies.commons.lang3.StringUtils;
import github.scarsz.discordsrv.dependencies.google.common.collect.Iterables;
import github.scarsz.discordsrv.dependencies.jda.api.entities.*;
import github.scarsz.discordsrv.dependencies.jda.api.interactions.components.ActionRow;
import github.scarsz.discordsrv.dependencies.jda.api.interactions.components.Button;
import github.scarsz.discordsrv.dependencies.jda.api.requests.RestAction;
import github.scarsz.discordsrv.dependencies.jda.api.utils.data.DataArray;
import github.scarsz.discordsrv.dependencies.jda.api.utils.data.DataObject;
import asia.buildtheearth.asean.discord.plotsystem.DiscordPS;
import asia.buildtheearth.asean.discord.plotsystem.core.system.events.PlotSystemEvents.*;
import asia.buildtheearth.asean.discord.plotsystem.core.database.ThreadStatus;
import asia.buildtheearth.asean.discord.plotsystem.core.database.WebhookEntry;
import asia.buildtheearth.asean.discord.plotsystem.core.providers.LayoutComponentProvider;
import asia.buildtheearth.asean.discord.plotsystem.core.providers.WebhookProvider;
import asia.buildtheearth.asean.discord.components.api.TextDisplay;
import asia.buildtheearth.asean.discord.components.api.ComponentV2;
import asia.buildtheearth.asean.discord.components.WebhookDataBuilder;
import asia.buildtheearth.asean.discord.plotsystem.core.system.io.lang.PlotNotification;
import asia.buildtheearth.asean.discord.plotsystem.core.system.io.lang.PlotInteraction;
import asia.buildtheearth.asean.discord.plotsystem.core.system.layout.InfoComponent;
import asia.buildtheearth.asean.discord.plotsystem.core.system.layout.Layout;
import asia.buildtheearth.asean.discord.plotsystem.core.system.layout.StatusComponent;
import asia.buildtheearth.asean.discord.plotsystem.core.system.layout.ReviewComponent;
import asia.buildtheearth.asean.discord.plotsystem.core.system.layout.NotificationComponent;
import asia.buildtheearth.asean.discord.plotsystem.core.system.embeds.StatusEmbed;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

import static asia.buildtheearth.asean.discord.plotsystem.ConfigPaths.*;
import static asia.buildtheearth.asean.discord.components.WebhookDataBuilder.WebhookData;
import static asia.buildtheearth.asean.discord.plotsystem.core.system.io.lang.Notification.ErrorMessage;
import static asia.buildtheearth.asean.discord.plotsystem.core.system.io.lang.Notification.PlotMessage;

/**
 * Main class for managing {@link ForumWebhook} used by all Plot-System functionality.
 *
 * <p>Class majority is used via {@link asia.buildtheearth.asean.discord.plotsystem.core.listeners.PlotSystemListener},
 * with some selective method usage for manual controls.</p>
 */
public final class PlotSystemWebhook extends AbstractPlotSystemWebhook {

    /**
     * Create a new PlotSystemWebhook instance,
     * this should only happen once for {@link DiscordPS} to register.
     *
     * @param webhook The forum webhook manager instance
     */
    public PlotSystemWebhook(DiscordPS plugin, ForumWebhook webhook) {
        super(plugin, webhook);
    }

    /**
     * Get the provider of this webhook which
     * provides webhook as references and validation method.
     *
     * @return The provider as interface
     */
    public WebhookProvider getProvider() {
        return this.webhook.getProvider();
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    protected CompletableFuture<Void> newThreadForPlotID(@NotNull PlotSystemThread thread,
                                                         @Nullable PlotSnapshotData plot,
                                                         boolean register,
                                                         boolean force) {

        if(plot == null) return CompletableFuture.failedFuture(
            new RuntimeException("Received null data to create plot.")
        );

        if(!force && this.plugin.getConfig().getBoolean(PLOT_RECLAIM_SAME_ENABLE, true)) {
            Optional<WebhookEntry> existingPlot = WebhookEntry.ifPlotExisted(thread.getPlotID());
            if(existingPlot.isPresent()) return this.addNewExistingPlot(existingPlot.get(), plot, register);
        }

        // Prepare plot data
        PlotData plotData = thread.getProvider().apply(plot);
        String threadName = thread.getApplier().apply(plotData);

        InfoComponent infoComponent = new InfoComponent(0, plotData);
        StatusComponent statusComponent = plotData.getAvatarFile().map(File::getName)
            .map(attachment -> new StatusComponent(1, plotData, attachment))
            .orElseGet(() -> new StatusComponent(1, plotData, plotData.getAvatarURL()));

        // Optional modification to info component if provided
        thread.getModifier().accept(plotData, infoComponent);

        List<ComponentV2> components = List.of(infoComponent.build(), statusComponent.build());

        return this.createNewPlotThread(threadName, plotData, components).handle((optMessage, error) -> {
            if(error != null) {
                ON_PLOT_CREATION_EXCEPTION.accept(thread.getPlotID(), error);
                throw new CompletionException(error);
            }

            if(register) this.registerNewPlot(plotData, thread.getPlotID(), optMessage::ifPresentOrElse);

            return null;
        });
    }

    /**
     * Create a new plot as forum thread with default values and register it to {@link WebhookEntry}.
     *
     * @param plotID A plot ID to be created
     * @param plotData initial plot data to create
     */
    @Nullable
    public CompletableFuture<Void> createAndRegisterNewPlot(int plotID,
                                                            @NotNull PlotSnapshotData plotData) {
        return this.createAndRegisterNewPlot(new PlotSystemThread(plotID), plotData);
    }

    /**
     * Create a new plot as forum thread and register it to {@link WebhookEntry}.
     *
     * @param thread The thread provider to get data from
     * @param plotData initial plot data to create
     */
    @Nullable
    public CompletableFuture<Void> forceRegisterNewPlot(@NotNull PlotSystemThread thread,
                                                        @NotNull PlotSnapshotData plotData) {
        return this.newThreadForPlotID(thread, plotData, true, true);
    }

    /**
     * Create a new plot as forum thread and register it to {@link WebhookEntry}.
     *
     * @param thread The thread provider to get data from
     * @param plotData initial plot data to create
     */
    @Nullable
    public CompletableFuture<Void> createAndRegisterNewPlot(@NotNull PlotSystemThread thread,
                                                            @NotNull PlotSnapshotData plotData) {
        return this.newThreadForPlotID(thread, plotData, true, false);
    }

    /**
     * Create a new plot as untracked thread,
     * this thread will not be able to be updated by the system after created.
     *
     * @param thread The thread provider to get data from
     * @param plotData initial plot data to create
     */
    @Nullable
    public CompletableFuture<Void> createNewUntrackedPlot(@NotNull PlotSystemThread thread,
                                                          @NotNull PlotSnapshotData plotData) {
        return this.newThreadForPlotID(thread, plotData, false, true);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    protected CompletableFuture<Void> addNewExistingPlot(@NotNull PlotSystemThread thread,
                                                         @NotNull PlotSnapshotData plot,
                                                         @Nullable String removeMemberID,
                                                         @Nullable Consumer<PlotData> onSuccess) {
        Optional<String> threadID = thread.getOptID().map(Long::toUnsignedString);

        if(threadID.isEmpty()) {
            Notification.notify(
                ErrorMessage.PLOT_REGISTER_ENTRY_EXCEPTION,
                String.valueOf(thread.getPlotID())
            );
            return null;
        }

        // Prepare plot data
        PlotData plotData = thread.getProvider().apply(plot);

        AvailableTag tag = ThreadStatus.valueOf(plot.status().getName()).toTag();
        long tagID = tag.getTag().getIDLong();
        String threadName = thread.getApplier().apply(plotData);

        PlotReclaimEvent event = new PlotReclaimEvent(thread.getPlotID(), plotData.getOwnerMentionOrName());

        // Update thread layout to correct status
        LayoutUpdater layoutUpdater = component -> updateExistingClaim(event, component, plotData, tag);

        CompletableFuture<Optional<MessageReference>> updateThreadLayoutAction = this.webhook.queueNewUpdateAction(
            this.webhook.getInitialLayout(threadID.get(), true).map(optLayout -> optLayout.flatMap(layoutUpdater)),
            data -> this.webhook.editInitialThreadMessage(threadID.get(), data, true),
            "ForumWebhook#getInitialLayout returns empty during #addNewExistingPlot.updateThreadLayoutAction"
        );

        // Edit thread's status tag
        CompletableFuture<Optional<DataObject>> editThreadAction = this.webhook
            .modifyThreadChannel(threadID.get(), threadName, Set.of(tagID), null, null, false, true)
            .submit();

        // Optionally add new owner of exist (and not the same as previous owner)
        Optional<CompletableFuture<Void>> optAddMemberAction = plotData.getOwnerDiscord().map(ISnowflake::getId)
            .map(newOwner -> (removeMemberID != null && !removeMemberID.equals(newOwner))
                ? this.webhook.addThreadMember(threadID.get(), newOwner).submit() : null
            );

        // Remove previous member
        CompletableFuture<Void> removeMemberAction = optAddMemberAction
            .map(_ -> this.webhook.removeThreadMember(threadID.get(), removeMemberID).submit())
            .orElse(CompletableFuture.completedFuture(null));

        CompletableFuture<Void> addMemberAction = optAddMemberAction.orElse(CompletableFuture.completedFuture(null));

        // Clear unnecessary notification message for new owner
        CompletableFuture<Optional<Void>> clearNotificationAction = this.webhook.queueNewUpdateAction(
            this.findClearableNotification(threadID.get()),
            data -> this.clearSentMessages(data, threadID.get())
        );

        CompletableFuture<Void> allAction = CompletableFuture.allOf(
            updateThreadLayoutAction.whenComplete(HANDLE_LAYOUT_EDIT_ERROR),
            editThreadAction.whenComplete(HANDLE_THREAD_EDIT_ERROR),
            removeMemberAction.whenComplete(HANDLE_EDIT_MEMBER_ERROR),
            addMemberAction.whenComplete(HANDLE_EDIT_MEMBER_ERROR),
            clearNotificationAction.whenComplete(HANDLE_THREAD_EDIT_ERROR)
        );

        return allAction.whenComplete((_, _) -> {
            // TODO: Same reason as in #updatePlot
            // if(error != null) ON_PLOT_OVERRIDING_EXCEPTION.accept(error);
            if(onSuccess != null) onSuccess.accept(plotData);
        });
    }

    /**
     * {@inheritDoc}
     */
    protected void registerNewPlot(@NotNull PlotData plotData, int plotID, long threadIDLong) {
        String threadID = Long.toUnsignedString(threadIDLong);
        boolean sendStatusEmbed = this.plugin.getConfig().getBoolean(PLOT_KEEP_STATUS_EMBED, false);

        StatusEmbed statusEmbed = new StatusEmbed(
            plotData, plotData.getPrimaryStatus(),
            this.getMessageReferenceURL(threadID, threadID)
        );

        WebhookData statusData = new WebhookDataBuilder()
                .setEmbeds(Collections.singletonList(statusEmbed.build()))
                .build();

        Consumer<Long> onMessageEntrySent = messageID -> {
            if(messageID == threadIDLong) {
                try {
                    WebhookEntry.deleteEntriesByThreadID(threadIDLong);
                }
                catch (SQLException ex) {
                    Notification.sendErrorEmbed(
                        ErrorMessage.PLOT_REGISTER_ENTRY_EXCEPTION,
                        ex.toString(),
                        String.valueOf(plotID)
                    );
                    return;
                }
            }

            // Save message data as new webhook entry
            plotData.getOwnerDiscord().ifPresentOrElse(
                (member) -> WebhookEntry.insertNewEntry(messageID,
                    threadIDLong,
                    plotID,
                    plotData.getPrimaryStatus(),
                    plotData.getOwner().getUniqueId().toString(),
                    member.getId()
                ),
                () -> WebhookEntry.insertNewEntry(messageID,
                    threadIDLong,
                    plotID,
                    plotData.getPrimaryStatus(),
                    plotData.getOwner().getUniqueId().toString()
                )
            );

            // Attach interaction row to the starter post, using the tracked ID in button IDs.
            List<ActionRow> interactions = this.createInitialInteraction(
                plotID,
                messageID,
                plotData.getPrimaryStatus(),
                plotData.getOwnerDiscord().map(ISnowflake::getIdLong).orElse(null)
            );
            // Add interactions before adding the plot owner to the thread.
            // Update thread layout to correct status
            LayoutUpdater layoutUpdater = component -> {
                List<ComponentV2> updated = new ArrayList<>();
                component.getLayout().forEach(layout -> updated.add(layout.build()));
                if (interactions != null) interactions.forEach(row -> {
                    // Translate action row to ComponentV2 API
                    ComponentV2 actionRow = new ComponentV2(1, "components", new ArrayList<>()) {};
                    DataArray items = actionRow.getArray("components");
                    row.getComponents().forEach(interaction -> items.add(interaction.toData()));
                    updated.add(actionRow);
                });

                return Optional.of(new WebhookDataBuilder()
                    .suppressMentions()
                    .suppressNotifications()
                    .forceComponentV2()
                    .setComponentsV2(updated)
                    .build());
            };

            CompletableFuture<Optional<MessageReference>> addInteractionAction = this.webhook.queueNewUpdateAction(
                    this.webhook.getInitialLayout(threadID, true).map(optLayout -> optLayout.flatMap(layoutUpdater)),
                    data -> this.webhook.editInitialThreadMessage(threadID, data, true),
                    "ForumWebhook#getInitialLayout returns empty during #registerNewPlot.addInteractionAction"
            );
            CompletableFuture<Void> addMemberAction = addInteractionAction
                .handle((_, _) -> (Void) null)
                .thenCompose(ignored -> plotData.getOwnerDiscord().map(ISnowflake::getId)
                    .map(newOwner -> this.webhook.addThreadMember(threadID, newOwner).submit())
                    .orElseGet(() -> CompletableFuture.completedFuture(null)));

            CompletableFuture.allOf(
                addInteractionAction.whenComplete(HANDLE_BUTTON_ATTACH_ERROR),
                addMemberAction.whenComplete(HANDLE_EDIT_MEMBER_ERROR)
            ).thenAccept(_ -> {
                // Notify the thread that plot is created
                this.onNotification(NotificationType.ON_CREATED, plotID, PlotMessage::getPlotMessage,
                    (notification, notifyMessage) -> {
                        this.sendNotification(
                            notification,
                            threadID,
                            plotData.getOwnerMentionOrName()
                        );

                        Notification.notify(
                            notifyMessage,
                            threadID,
                            String.valueOf(plotID),
                            plotData.getOwnerMentionOrName()
                        );
                    }
                );
            });
        };

        if(sendStatusEmbed) {
            webhook.sendMessageInThread(threadID, statusData, false, true).queue(optMsg ->
                optMsg.ifPresentOrElse(
                    message -> onMessageEntrySent.accept(message.getMessageIdLong()),
                    () -> Notification.notify(ErrorMessage.PLOT_REGISTER_UNKNOWN_EXCEPTION)
                ),
                error -> ON_PLOT_REGISTER_EXCEPTION.accept(plotID, error)
            );
        }
        else onMessageEntrySent.accept(threadIDLong);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    public <T extends PlotEvent>
    CompletableFuture<PlotSystemThread.UpdateAction> updatePlot(@NotNull PlotSystemThread.UpdateAction action,
                                                                @Nullable T event,
                                                                @NotNull ThreadStatus status) {
        String messageID = action.messageID();
        String threadID = action.threadID();
        AvailableTag tag = status.toTag();
        MemberOwnable owner = new MemberOwnable(action.entry().ownerUUID());

        LayoutUpdater layoutUpdater = component -> fetchLayoutData(action.plotID(), event, component, owner, tag);
        boolean starterPostEntry = action.entry().messageID() == action.entry().threadID();
        MessageUpdater messageUpdater = message -> fetchStatusMessage(
            event, message, action.entry(), owner, status, !starterPostEntry
        );
        MessageUpdater starterPostUpdater = message -> fetchStatusMessage(
            event, message, action.entry(), owner, status, false
        );

        // 1st update the thread layout components (the one that display main plot information)
        final CompletableFuture<Optional<MessageReference>> updateLayoutAction = this.webhook.queueNewUpdateAction(
            this.webhook.getInitialLayout(threadID, true).map(optLayout -> optLayout.flatMap(layoutUpdater)),
            data -> this.webhook.editInitialThreadMessage(threadID, data, true),
            "ForumWebhook#getInitialLayout returns empty during #updatePlot.updateLayoutAction"
        );

        // 2nd update thread data, in this case is the status tag
        final CompletableFuture<Optional<DataObject>> updateThreadAction = this.fetchThreadData(threadID, event, owner, tag);

        // 3rd update the tracker status message
        final CompletableFuture<Optional<MessageReference>> updateMessageAction = this.webhook.queueNewUpdateAction(
            this.webhook.getWebhookMessage(threadID, messageID, true).map(optMessage -> optMessage.flatMap(messageUpdater)),
            data -> this.webhook.editThreadMessage(threadID, messageID, data, true),
            "ForumWebhook#getWebhookMessage returns empty during #updatePlot.updateMessageAction"
        );

        final CompletableFuture<Optional<MessageReference>> updateStarterPostButtonsAction = starterPostEntry
            ? CompletableFuture.completedFuture(Optional.empty())
            : this.webhook.queueNewUpdateAction(
                this.webhook.getWebhookMessage(threadID, threadID, true)
                    .map(optMessage -> optMessage.flatMap(starterPostUpdater)),
                data -> this.webhook.editThreadMessage(threadID, threadID, data, true)
            );

        // Wait for all action to complete and return it whether error or not
        // Error action will be handled as notification log
        final CompletableFuture<Void> allAction = CompletableFuture.allOf(
            updateLayoutAction.whenComplete(HANDLE_LAYOUT_EDIT_ERROR),
            updateThreadAction.whenComplete(HANDLE_THREAD_EDIT_ERROR),
            updateMessageAction.whenComplete(HANDLE_MESSAGE_EDIT_ERROR),
            updateStarterPostButtonsAction.whenComplete(HANDLE_MESSAGE_EDIT_ERROR)
        );

        return allAction.handle((_, _) -> {
            // TODO: This is the handler if SOME action throw an error,
            //       it already got handled by each respective .whenComplete
            //       but it might be useful to send an overall error notif
            // if(error != null) ON_PLOT_UPDATE_EXCEPTION.accept(event, error);

            this.updateEntryStatus(action.entry().messageID(), status, event);

            return action;
        });
    }

    /**
     * {@inheritDoc}
     */
    protected void sendNotification(@NotNull PlotNotification type,
                                 @NotNull String threadID,
                                 @NotNull Function<String, String> content) {

        // Exit if this notification is disabled
        if(!this.plugin.getConfig().getBoolean(type.getKey(), true)) return;

        // Parse message from language file
        String message = content.apply(DiscordPS.getMessagesLang().get(type));
        NotificationComponent notification = new NotificationComponent(0, type.toComponent(), message);

        WebhookData data = new WebhookDataBuilder()
                .forceComponentV2()
                .setComponentsV2(Collections.singletonList(notification.build()))
                .build();

        this.webhook.sendMessageInThread(threadID, data, true, true).queue();
    }

    public @NotNull CompletableFuture<?> sendFeedback(int plotID,
                                                      @NotNull WebhookEntry entry,
                                                      @NotNull String rawContent,
                                                      @NotNull String threadID,
                                                      @Nullable String feedbackID) {

        String title = this.getMetadata().newFeedbackNotification().replace(Format.OWNER, this.parseOwnerMention(entry));
        Optional<List<File>> reviewMedia = ReviewComponent.getOptMedia(plotID, feedbackID);
        ReviewComponent component = new ReviewComponent(rawContent, null, Constants.BLUE, reviewMedia.orElse(null));

        Collection<ComponentV2> components = (StringUtils.isBlank(title))
                ? Collections.singletonList(component.build())
                : List.of(new TextDisplay(title), component.build());

        WebhookData webhookData = new WebhookDataBuilder()
                .setComponentsV2(components)
                .forceComponentV2()
                .build();

        reviewMedia.ifPresent(files -> files.forEach(webhookData::addFile));

        return this.webhook.sendMessageInThread(threadID, webhookData, true, true).submit();
    }

    /**
     * Update a plot as submitted
     *
     * @param event The submit event containing plot ID to update
     */
    public void onPlotSubmit(@NotNull PlotSubmitEvent event) {
        this.updatePlot(event, ThreadStatus.finished, plot ->
            onNotification(NotificationType.ON_SUBMITTED, plot.plotID(), PlotMessage::getPlotMessage,
                (notification, message) -> {
                    final String ownerMention = parseOwnerMention(plot.entry());
                    this.sendNotification(
                        notification,
                        String.valueOf(plot.plotID()),
                        plot.threadID(),
                        ownerMention
                    );

                    Notification.notifyWithContent(
                        message,
                        plot.entry().ownerID() == null ? null : ownerMention,
                        plot.threadID(),
                        String.valueOf(event.getPlotID()),
                        String.valueOf(Instant.now().getEpochSecond()),
                        ownerMention
                    );
                }
            )
        );
    }

    /**
     * Update a plot as abandoned
     *
     * @param event The submit event containing plot ID to update
     */
    public void onPlotAbandon(@NotNull PlotAbandonedEvent event) {
        this.updatePlot(event, ThreadStatus.abandoned, plot ->
            onNotification(NotificationType.ON_ABANDONED, plot.plotID(), notification -> {
                final String ownerMention = parseOwnerMention(plot.entry());

                this.sendNotification(notification,
                    plot.threadID(),
                    ownerMention
                );

                Notification.notify(
                    PlotMessage.getAbandonMessage(event.getReason()),
                    plot.threadID(),
                    String.valueOf(event.getPlotID())
                );
            }
        ));
    }

    /**
     * Trigger plot undo event by type as the following:
     * <ul>
     *     <li>{@link PlotUndoReviewEvent} notify owner as their plot review has been revoked.</li>
     *     <li>{@link PlotUndoSubmitEvent} notify owner that they undid their plot submission.</li>
     * </ul>
     *
     * @param event The undo event
     * @param <T> THe type of plot undo event.
     */
    public <T extends PlotUndoEvent> void onPlotUndo(@NotNull T event) {
        switch (event) {
            case PlotUndoReviewEvent undo:
                this.updatePlot(undo, ThreadStatus.finished,
                    action -> onNotification(NotificationType.ON_UNDO_REVIEW, action.plotID(),
                        notification -> this.sendNotification(notification, action.threadID())
                    ));
                return;
            case PlotUndoSubmitEvent undo:
                this.updatePlot(undo, ThreadStatus.on_going,
                    action -> onNotification(NotificationType.ON_UNDO_SUBMIT, action.plotID(),
                        notification -> this.sendNotification(notification, action.threadID())
                    ));
                return;
            default: throw new IllegalStateException("Illegal PlotUndoEvent: " + event);
        }
    }

    /**
     * Trigger plot review event by type as the following:
     * <ul>
     *     <li>{@link PlotApprovedEvent} notify owner as their plot is approved and attach feedback button.</li>
     *     <li>{@link PlotRejectedEvent} notify owner as their plot is rejected and attach rejected reason button.</li>
     *     <li>{@link PlotFeedbackEvent} update the plot's feedback button and notify owner that feedback is available.</li>
     * </ul>
     *
     * @param event The review event
     * @param <T> THe type of plot review event.
     */
    public <T extends PlotReviewEvent> void onPlotReview(@NotNull T event) {
        switch (event) {
            case PlotApprovedEvent approved: {
                this.updatePlot(approved, ThreadStatus.approved, action ->
                    onNotification(NotificationType.ON_APPROVED, action.plotID(), PlotMessage::getPlotMessage,
                        (notification, message) -> {
                            final String ownerMention = parseOwnerMention(action.entry());
                            this.sendNotification(notification, action.threadID(), ownerMention);
                            Notification.notify(message, action.threadID(), String.valueOf(action.plotID()));
                        }
                    ));
                return;
            }
            case PlotRejectedEvent rejected: {
                this.updatePlot(rejected, ThreadStatus.rejected, action ->
                    onNotification(NotificationType.ON_REJECTED, action.plotID(), PlotMessage::getPlotMessage,
                        (notification, message) -> {
                            final String ownerMention = parseOwnerMention(action.entry());
                            this.sendNotification(notification, action.threadID(), ownerMention);
                            Notification.notify(message, action.threadID(), String.valueOf(action.plotID()));
                        }
                    ));
                return;
            }
            case PlotFeedbackEvent feedback: {
                this.setFeedback(feedback.getFeedback(), PlotSystemThread.UpdateAction.fromEvent(event));
                return;
            }
            default: throw new IllegalStateException("Illegal PlotReviewEvent: " + event);
        }
    }

    /**
     * Deliver an integration-owned inactivity reminder to a tracked plot thread.
     *
     * <p>Honours {@code plot-notification.on-plot-inactivity} and Plot-System's
     * cancellable {@link com.alpsbte.plotsystem.api.event.PlotNotificationIntentEvent}.</p>
     *
     * @return {@code true} when Discord accepted the reminder for delivery
     */
    public CompletableFuture<Boolean> sendInactivityReminder(@NotNull InactivityNoticeEvent event) {
        PlotNotification notification = PlotNotification.ON_INACTIVITY;
        if(!this.plugin.getConfig().getBoolean(notification.getKey(), true)) {
            return CompletableFuture.completedFuture(false);
        }
        if(!NotificationIntents.allow(NotificationType.ON_INACTIVITY, event.getPlotID())) {
            return CompletableFuture.completedFuture(false);
        }

        Optional<WebhookEntry> optionalEntry = WebhookEntry.ifPlotExisted(event.getPlotID());
        if(optionalEntry.isEmpty()) return CompletableFuture.completedFuture(false);

        WebhookEntry entry = optionalEntry.get();
        String owner = parseOwnerMention(entry);
        String timestamp = event.getAbandonmentAt() == null
            ? ""
            : String.valueOf(event.getAbandonmentAt().getEpochSecond());
        String abandonment = event.getAbandonmentAt() == null
            ? DiscordPS.getMessagesLang().get(PlotInteraction.INACTIVITY_ABANDONMENT_NONE)
            : DiscordPS.getMessagesLang().get(PlotInteraction.INACTIVITY_ABANDONMENT_SCHEDULED)
                .replace(Format.TIMESTAMP, timestamp);
        String message = DiscordPS.getMessagesLang().get(notification)
            .replace(Format.OWNER, owner)
            .replace(Format.DAYS, String.valueOf(event.getInactivityDays()))
            .replace(Format.ABANDONMENT, abandonment)
            .replace(Format.TIMESTAMP, timestamp);

        NotificationComponent component = new NotificationComponent(0, notification.toComponent(), message);

        WebhookData data = new WebhookDataBuilder()
                .forceComponentV2()
                .setComponentsV2(Collections.singletonList(component.build()))
                .build();

        return this.webhook.sendMessageInThread(Long.toUnsignedString(entry.threadID()), data, true, true)
            .submit()
            .thenApply(ignored -> true);
    }

    /**
     * Set the plot's feedback data and update its review button according to the plot status.
     * (given by {@linkplain PlotSystemThread.UpdateAction the update action})
     *
     * <p>Note: The feedback value of blank/null string or the exact match of {@code "No Feedback"} is ignored.</p>
     *
     * @param feedback The feedback to be saved in {@link WebhookEntry}
     * @param action The update action for where the feedback button located
     */
    public void setFeedback(String feedback, @Nullable PlotSystemThread.UpdateAction action) {
        if(action == null) return;

        // Legacy Plot-System v4 where null feedback as sent as "No Feedback"
        if(StringUtils.isBlank(feedback) || Objects.equals(feedback, "No Feedback")) return;

        final String label;
        final BiFunction<String, String, Button> style;

        switch (action.entry().status()) {
            case approved -> {
                label = this.getMetadata().approvedFeedbackLabel();
                style = Button::success;
            }
            case rejected -> {
                label = this.getMetadata().rejectedFeedbackLabel();
                style = Button::danger;
            }
            default -> {
                label = this.getMetadata().feedbackButtonLabel();
                style = Button::primary;
            }
        }

        // Send notification to owner when feedback button is set
        long feedbackUserID = resolveFeedbackUserID(action.entry());
        long feedbackMessageID = action.entry().messageID();
        MessageUpdater messageUpdater = message -> updateFeedbackButton(
            message,
            action.plotID(),
            feedbackMessageID,
            feedbackUserID,
            label,
            style,
            action.entry().messageID() == action.entry().threadID()
        );

        // Keep legacy status-message buttons working and update starter-post buttons when present.
        CompletableFuture<Optional<MessageReference>> setFeedbackAction = this.webhook.queueNewUpdateAction(
            this.webhook.getWebhookMessage(action.threadID(), action.messageID(), true).map(opt -> opt.flatMap(messageUpdater)),
            data -> this.webhook.editThreadMessage(action.threadID(), action.messageID(), data, true),
            "ForumWebhook#getWebhookMessage returns empty during #setFeedback.setFeedbackAction"
        );
        CompletableFuture<Optional<MessageReference>> setStarterPostAction = action.entry().messageID() == action.entry().threadID()
            ? CompletableFuture.completedFuture(Optional.empty())
            : this.webhook.queueNewUpdateAction(
                this.webhook.getWebhookMessage(action.threadID(), action.threadID(), true).map(opt -> opt.flatMap(message ->
                    updateFeedbackButton(
                        message,
                        action.plotID(),
                        feedbackMessageID,
                        feedbackUserID,
                        label,
                        style,
                        false
                    )
                )),
                data -> this.webhook.editThreadMessage(action.threadID(), action.threadID(), data, true)
            );

        CompletableFuture.allOf(setFeedbackAction, setStarterPostAction).whenComplete((_, failed) -> {
            if(failed != null) ON_PLOT_FEEDBACK_EXCEPTION.accept(failed);

            try { // Update feedback data entry
                WebhookEntry.updateEntryFeedback(action.entry().messageID(), feedback);

                // Send notification
                onNotification(NotificationType.ON_REVIEWED, action.plotID(), notification -> {
                    final String owner = parseOwnerMention(action.entry());
                    this.sendNotification(notification, label, action.threadID(), owner);
                });
            }
            catch (SQLException ex) {
                Notification.sendErrorEmbed(
                    ErrorMessage.PLOT_FEEDBACK_SQL_EXCEPTION,
                    ex.toString(),
                    String.valueOf(action.plotID())
                );
            }
        });
    }

    private Optional<WebhookData> updateFeedbackButton(@NotNull Message message,
                                                        int plotID,
                                                        long feedbackMessageID,
                                                        long feedbackUserID,
                                                        @NotNull String label,
                                                        @NotNull BiFunction<String, String, Button> style,
                                                        boolean addWhenMissing) {
        if(message.getActionRows().isEmpty()) {
            if(!addWhenMissing) return Optional.empty();

            Button button = style.apply(
                AvailableButton.FEEDBACK_BUTTON.resolve(feedbackMessageID, feedbackUserID, plotID),
                label
            );
            return Optional.of(new WebhookDataBuilder()
                .setComponents(Collections.singletonList(ActionRow.of(button)))
                .build());
        }

        ActionRow componentRow = message.getActionRows().getFirst();
        return this.fetchReviewButton(
                componentRow, plotID, feedbackMessageID, feedbackUserID, label, style, Function.identity())
            .map(new WebhookDataBuilder()::setComponents)
            .map(WebhookDataBuilder::build);
    }

    /**
     * Fetch and add new claim to plot status.
     * Will replace the latest claim to the given status if given repeated member.
     *
     * @param event The reclaim event to add as history message
     * @param component The layout to fetch
     * @param owner The new claim owner
     * @param tag The claim status as tag reference
     * @return Updated data
     */
    @NotNull
    private Optional<WebhookData> updateExistingClaim(@NotNull PlotReclaimEvent event,
                                                      @NotNull Layout component,
                                                      MemberOwnable owner,
                                                      AvailableTag tag) {
        // Update layout data
        UUID ownerUUID = owner.getOwner().getUniqueId();
        List<ComponentV2> updated = new ArrayList<>();
        int latestPosition = 0;
        boolean repeatedLatestMember = false;
        boolean doUploadAvatar = true;
        boolean keepPastUser = this.plugin.getConfig().getBoolean(PLOT_KEEP_ABANDONED_USER, false);
        Map<UUID, String> savedUUID = new HashMap<>();

        for(LayoutComponentProvider<?, ?> layout : component.getLayout()) {
            switch (layout) {
                case InfoComponent infoComponent:
                    infoComponent.addHistory(event);
                    infoComponent.setAccentColor(tag.getColor());
                    break;
                case StatusComponent statusComponent:
                    statusComponent.getThumbnailAttachment()
                        .<Consumer<UUID>>map(filename -> saved -> savedUUID.put(saved, filename))
                        .ifPresent(saved -> saved.accept(statusComponent.getThumbnailOwner()));
                    // Latest status component
                    if (latestPosition + 1 == component.getLayout().size()) {
                        repeatedLatestMember = ownerUUID.equals(statusComponent.getThumbnailOwner());
                    }

                    if (repeatedLatestMember) {
                        statusComponent.changeStatusMessage(StatusComponent.DisplayMessage.fromTag(tag));
                        statusComponent.setAccentColor(tag.getColor());
                    }
                    else if(!keepPastUser) {
                        // Skip all status component if we're ignoring past users
                        // (unless it's the new owner)
                        latestPosition += 1;
                        continue;
                    }

                    break;
                default:
                    throw new IllegalStateException("Unexpected value: " + layout);
            }

            latestPosition += 1;
            updated.add(layout.build());
        }

        // Add new claim owner to the status &
        // check if attachment for avatar is already in the message
        String attachmentFile = null;
        if(!repeatedLatestMember) {
            if (savedUUID.containsKey(ownerUUID))
                // First we look if this owner has previously
                // claimed this plot before, so we don't have
                // to modify attachment files of this component
                attachmentFile = savedUUID.get(ownerUUID);

            if (attachmentFile == null) {
                // No previous owner avatar file attached
                if(owner.getAvatarFile().isPresent())
                    attachmentFile = owner.getAvatarFile().get().getName();
                else
                    // Cannot restore avatar attachment, nothing to upload
                    doUploadAvatar = false;
            }

            StatusComponent newClaim;
            if (attachmentFile != null)
                newClaim = new StatusComponent(
                    latestPosition, tag.toStatus(), ownerUUID,
                    owner.getOwnerMentionOrName(),
                    attachmentFile
                );
            else newClaim = new StatusComponent( // Fallback URL
                    latestPosition, tag.toStatus(), ownerUUID,
                    owner.getOwnerMentionOrName(),
                    owner.getAvatarURL()
            );
            updated.add(newClaim.build());
        }
        else doUploadAvatar = false; // new claim is repeating

        WebhookData updatedData = new WebhookDataBuilder()
                .suppressMentions()
                .suppressNotifications()
                .forceComponentV2()
                .setComponentsV2(updated)
                .build();

        if(doUploadAvatar) {
            // Restore all avatar attachments if it is modified by new owner's avatar
            savedUUID.forEach((UUID, apiName) -> {
                if(UUID == null || UUID.equals(ownerUUID))
                    return;
                MemberOwnable ownable = new MemberOwnable(UUID.toString());
                // TODO: This API call would fails if we can't restore an attachment file here
                //       Maybe here would be nice to attach a fallback- static data URI (same as in #fetchLayoutData)
                ownable.getAvatarFile().ifPresent(avatar -> updatedData.addFile(avatar, apiName));
            });
            // Add our new owner's avatar attachment
            updatedData.addFile(owner.getAvatarFile().get(), attachmentFile);
        }

        return Optional.of(updatedData);
    }

    /**
     * Updates the thread's metadata on Discord based on the given plot event.
     * <p>
     * This method modifies the thread's tags using the specified {@link AvailableTag}. If the event is a
     * {@link PlotArchiveEvent}, it additionally updates the thread's name to reflect archival status and
     * sets the auto-archive duration to 1 day (1440 minutes).
     * </p>
     *
     * @param threadID the ID of the Discord thread to update
     * @param event the event triggering the update; if {@code null}, only tag data will be updated
     * @param owner the {@link MemberOwnable} instance representing the event's owner
     * @param tag the {@link AvailableTag} to apply to the thread
     * @param <T> the type of the plot event
     * @return a {@link CompletableFuture} containing an {@link Optional} result from the thread update
     */
    @NotNull
    private <T extends PlotEvent>
    CompletableFuture<Optional<DataObject>> fetchThreadData(@NotNull String threadID,
                                                            @Nullable T event,
                                                            @NotNull MemberOwnable owner,
                                                            @NotNull AvailableTag tag) {
        Set<Long> tags = Set.of(tag.getTag().getIDLong());
        if(event instanceof PlotArchiveEvent) {
            if(tag != AvailableTag.ARCHIVED) DiscordPS.warning("Expected tag: "
                + AvailableTag.ARCHIVED.name()
                + " for " + event.getClass().getSimpleName()
                + "(Got: " + tag.name() + ")"
            );

            // Archive event will insert archive prefix to thread name if specified
            final String threadName = PlotSystemWebhook
                    .getOptArchiveThreadName(event.getPlotID())
                    .map(thread -> thread.apply(owner))
                    .orElse(null);

            // Archived thread will be auto locked in one day (1440 minutes)
            return this.webhook.modifyThreadChannel(threadID, threadName, tags, 1440, null, null, true).submit();
        }
        return this.webhook.editThreadChannelTags(threadID, tags, true).submit();
    }

    /**
     * Fetch the layout component with new event by the given layout data
     * and return as a new updated webhook data.
     *
     * @param plotID The plotID to be updated
     * @param event The event
     * @param component The layout component to be updated
     * @param owner The owner of this layout data
     * @param tag The primary tag to be applied
     * @return The given layout updated and built to webhook data
     * @param <T> The type of event that will be fetched
     */
    @NotNull
    private <T extends PlotEvent>
    Optional<WebhookData> fetchLayoutData(int plotID,
                                          @Nullable T event,
                                          @NotNull Layout component,
                                          @NotNull MemberOwnable owner,
                                          @NotNull AvailableTag tag) {
        // Check if layout attachment(s) is modified
        boolean modified = false;

        // Update layout data
        List<ComponentV2> updated = new ArrayList<>();
        List<File> imageList = new ArrayList<>();
        Map<UUID, String> ownerList = new HashMap<>();

        for(LayoutComponentProvider<?, ?> layout : component.getLayout()) {
            switch (layout) {
                // Edit info component accent and history as well as add new images if exist
                case InfoComponent infoComponent:
                    // Edit accent base on updated event
                    if (!infoComponent.getAccentColor().equals(tag.getColor())) {
                        infoComponent.addHistory(event);
                        infoComponent.setAccentColor(tag.getColor());
                    }

                    Function<File, Boolean> fetcher = file -> {
                        imageList.add(file);
                        return infoComponent.addAttachment(file.getName()) == null;
                    };

                    // Fetch the plot's media every update call,
                    // return as modified if info component successfully registered image gallery
                    modified = PlotData.fetchMediaFolder(PlotData.checkMediaFolder(plotID), fetcher);

                    if(modified) infoComponent.registerImageGallery();

                    break;
                // Check for status and sync it with event type
                case StatusComponent statusComponent:
                    if(statusComponent.getThumbnailOwner() != null) {
                        statusComponent.getThumbnailAttachment()
                            .<Consumer<UUID>>map(filename -> saved -> ownerList.put(saved, filename))
                            .ifPresent(saved -> saved.accept(statusComponent.getThumbnailOwner()));
                        // If owner is confirmed to not be right, skip the process
                        if(!statusComponent.getThumbnailOwner().equals(owner.getOwner().getUniqueId()))
                            break;
                    }
                    else { // unknown owner
                        String error = "Cannot verify owner of a status component in the position: "
                                + statusComponent.getLayoutPosition() + " (Plot ID: " + plotID + ")";
                        DiscordPS.warning(error);
                        Notification.sendErrorEmbed(error);
                    }

                    statusComponent.setAccentColor(tag.getColor());
                    statusComponent.changeStatusMessage(StatusComponent.DisplayMessage.fromTag(tag));

                    break;
                default:
                    throw new IllegalStateException("Unexpected value: " + layout);
            }
            updated.add(layout.build());
        }

        WebhookData updatedData = new WebhookDataBuilder()
                .suppressNotifications()
                .suppressMentions()
                .forceComponentV2()
                .setComponentsV2(updated)
                .build();

        if(modified) {
            imageList.forEach(updatedData::addFile);

            // Reference to previous attachment will get reset if there are new file attached.
            // We have to attach it back to the message to restore the attachment data.
            ownerList.forEach((UUID, apiName) -> {
                MemberOwnable ownable = new MemberOwnable(UUID.toString());
                ownable.getAvatarFile().ifPresent(avatar -> updatedData.addFile(avatar, apiName));
            });
        }

        return Optional.of(updatedData);
    }

    /**
     * Fetch status embed and/or status interactions as webhook data.
     *
     * <p>This also fetch if (any) new button interactions is needed
     * from looking at the {@linkplain PlotEvent event} instance.</p>
     *
     * @param event The event that triggers this update action, can be null.
     * @param message The current message containing the status embed or interactions to be updated.
     * @param entry The entry data of this plot.
     * @param owner The owner of this plot data.
     * @param status The status of this plot.
     * @return Updated webhook data, or empty when no status embed or interaction needs changes.
     * @param <T> The event representing this current status message.
     */
    @NotNull
    private <T extends PlotEvent>
    Optional<WebhookData> fetchStatusMessage(@Nullable T event,
                                             @NotNull Message message,
                                             @NotNull WebhookEntry entry,
                                             @NotNull MemberOwnable owner,
                                             @NotNull ThreadStatus status,
                                             boolean includeStatusEmbed) {

        WebhookDataBuilder data = new WebhookDataBuilder();
        if(includeStatusEmbed) {
            String threadID = Long.toUnsignedString(entry.threadID());
            StatusEmbed statusEmbed = new StatusEmbed(owner, status, this.getMessageReferenceURL(threadID, threadID));
            data.setEmbeds(Collections.singletonList(statusEmbed.build()));
        }

        // Check interaction to update
        if(message.getActionRows().isEmpty())
            return includeStatusEmbed ? Optional.of(data.build()) : Optional.empty();

        ActionRow componentRow = message.getActionRows().getFirst();

        Optional<Collection<? extends ActionRow>> interactions = switch (event) {
            case PlotReviewEvent review -> fetchReviewButton(componentRow, review, entry);
            case null, default -> fetchInteractionButton(event, componentRow);
        };

        // Set new component if it is modified
        interactions.ifPresent(data::setComponents);

        return includeStatusEmbed || interactions.isPresent()
            ? Optional.of(data.build())
            : Optional.empty();
    }

    /**
     * Fetch the status interaction row if it should be updated or not
     *
     * @param plotEvent The event to determine interactions to update=
     * @param interactionRow The action row object to be updated
     * @return Optional of the updated component, empty if there's nothing to update
     * @param <T> The type of plot event
     */
    @NotNull
    private <T extends PlotEvent>
    Optional<Collection<? extends ActionRow>> fetchInteractionButton(@Nullable T plotEvent,
                                                                     @NotNull ActionRow interactionRow) {

        List<Button> buttons = new ArrayList<>();

        // Closure Event: Make all interactive button disabled if the plot is closed
        if(plotEvent instanceof PlotClosureEvent) {
            fetchButtons(interactionRow, (component, optButton) -> optButton
                .map(button -> switch (AvailableButton.valueOf(button.getType())) {
                    case AvailableButton.FEEDBACK_BUTTON ->
                            Button.secondary(button.getRawID() + "/Locked", Emoji.fromUnicode("U+1F512"));
                    case AvailableButton.HELP_BUTTON ->
                            Button.primary(button.getRawID() + "/Locked", component.getLabel());
                    default -> null;
                })
                .or(() -> Optional.ofNullable(buttons.isEmpty()? component : null))
                .map(Button::asDisabled)
                .ifPresent(buttons::add)
            );
        }

        // Undo Review: Filter out feedback button from the interaction row
        if(plotEvent instanceof PlotUndoReviewEvent) {
            fetchButtons(interactionRow, (component, optButton) -> optButton
                .filter(button -> !button.getType().equals(AvailableButton.FEEDBACK_BUTTON.name()))
                .map(PluginComponent::get)
                .or(() -> Optional.ofNullable(optButton.isPresent()? null : component))
                .ifPresent(buttons::add)
            );
        }

        // Plot Submit: Check the plot has been previously reviewed
        if(plotEvent instanceof PlotSubmitEvent) {
            fetchButtons(interactionRow, (component, optButton) -> optButton
                .map(button -> {
                    if(!button.getType().equals(AvailableButton.FEEDBACK_BUTTON.name())) return button.get();

                    // If so, set it as generic feedback button (Not red or green)
                    Button review = Button.primary(button.getRawID(), this.getMetadata().feedbackButtonLabel());

                    if(button.get().isDisabled()) return review.asDisabled();

                    return review;
                })
                .or(() -> Optional.ofNullable(optButton.isPresent()? null : component))
                .ifPresent(buttons::add)
            );
        }

        return Optional.of(buttons)
                .filter(data -> !data.isEmpty())
                .map(ActionRow::of)
                .map(Collections::singletonList);
    }

    /**
     * Retrieve a {@link PlotReviewEvent} and fetch a review button in the given {@linkplain ActionRow}.
     *
     * <p>This will either add a disabled button if the feedback is {@code null} or blank,
     * or an enabled button referencing to the feedback data.</p>
     *
     * @param actionRow The action row to be checked and apply new button to.
     * @param reviewEvent The event instance (Must be review event)
     * @param entry Plot webhook entry (for feedback text and owner identity)
     * @return Optional of the modified {@linkplain ActionRow}
     * @param <T> The type of the review event, currently only {@link PlotApprovedEvent} and {@link PlotRejectedEvent} is functional.
     */
    @NotNull
    private <T extends PlotReviewEvent>
    Optional<Collection<? extends ActionRow>> fetchReviewButton(@NotNull ActionRow actionRow,
                                                                @NotNull T reviewEvent,
                                                                @NotNull WebhookEntry entry) {
        // Plot Reviews: Check and update feedback button
        boolean hasFeedback = StringUtils.isNotBlank(entry.feedback());
        Function<Button, Button> style = hasFeedback? Button::asEnabled : Button::asDisabled;
        long userID = resolveFeedbackUserID(entry);
        long messageID = entry.messageID();

        return switch (reviewEvent) {
            case PlotApprovedEvent ignored -> {
                String label = hasFeedback? this.getMetadata().approvedFeedbackLabel() : this.getMetadata().approvedNoFeedbackLabel();
                yield this.fetchReviewButton(actionRow, reviewEvent.getPlotID(), messageID, userID, label, Button::success, style);
            }
            case PlotRejectedEvent ignored -> {
                String label = hasFeedback? this.getMetadata().rejectedFeedbackLabel() : this.getMetadata().rejectedNoFeedbackLabel();
                yield this.fetchReviewButton(actionRow, reviewEvent.getPlotID(), messageID, userID, label, Button::danger, style);
            }
            case PlotReviewEvent ignored -> Optional.empty();
        };
    }


    /**
     * Fetch a plot's review button with the given settings.
     *
     * <p>This will first check if the given action row already has existing review button,
     * edit the button by given parameter, or add a new button using the parameter.</p>
     *
     * @param actionRow The action row to be checked and apply new button to.
     * @param plotID The plotID of this reviewing button.
     * @param messageID Fallback message ID when no help button exists to copy identity from.
     * @param userID Fallback Discord user ID ({@code 0} when the owner is not linked).
     * @param label New button label text.
     * @param style New button style as its reference function.
     *              ({@link Button#primary(String, String) Button::primary},
     *              {@link Button#secondary(String, String) Button::secondary},
     *              {@link Button#danger(String, String) Button::danger},
     *              {@link Button#success(String, String) Button::success}).
     * @param modifier Modifier to be applied to the button result (like {@link Button#asDisabled() Button::asDisabled})
     * @return Non-empty optional of the modified {@linkplain ActionRow}
     */
    @NotNull
    private Optional<Collection<? extends ActionRow>> fetchReviewButton(@NotNull ActionRow actionRow, int plotID,
                                                                        long messageID, long userID,
                                                                        @NotNull String label,
                                                                        @NotNull BiFunction<String, String, Button> style,
                                                                        @NotNull Function<Button, Button> modifier) {
        List<Button> buttons = new ArrayList<>();

        // Parse for buttons data and check if review button exist
        // Then apply the supplied button with supplied modifier
        List<Button> row = fetchButtons(actionRow, (ignored, optButton) -> optButton
                .filter(button -> button.getType().equals(AvailableButton.FEEDBACK_BUTTON.name()))
                .map(button ->  modifier.apply(style.apply(button.getRawID(), label)))
                .ifPresent(buttons::add)
        );

        // Review data is not empty, feedback button is already attached
        if(!buttons.isEmpty()) {
            // Retain all non-feedback button
            fetchButtons(row, (component, optButton) -> optButton
                    .filter(button -> !button.getType().equals(AvailableButton.FEEDBACK_BUTTON.name()))
                    .map(PluginComponent::get)
                    .or(() -> Optional.ofNullable(optButton.isPresent()? null : component))
                    .ifPresent(buttons::add)
            );

            return Optional.of(buttons)
                    .map(ActionRow::of)
                    .map(Collections::singletonList);
        }

        return this.addFeedbackButton(actionRow, messageID, userID, (msgID, usrID) -> modifier.apply(
                style.apply(AvailableButton.FEEDBACK_BUTTON.resolve(msgID, usrID, plotID), label)
        ));
    }


    /**
     * Fetch a new feedback button into message.
     *
     * @param fallbackMessageID Used when the row has no help button to copy IDs from
     * @param fallbackUserID Used when the row has no help button ({@code 0} = unlinked owner)
     * @param onButtonSet Invoke when setting button with message ID and owner ID, use this to supply button style.
     * @return The updated component data built as {@link WebhookData}
     */
    @NotNull
    private Optional<Collection<? extends ActionRow>> addFeedbackButton(@NotNull ActionRow componentRow,
                                                                        long fallbackMessageID,
                                                                        long fallbackUserID,
                                                                        @NotNull BiFunction<Long, Long, Button> onButtonSet) {
        List<Button> buttons = new ArrayList<>();
        boolean[] createdFromHelp = { false };

        fetchButtons(componentRow, (component, optButton) -> {
            optButton // Find settings from attached help button then apply it as a new feedback button
                    .filter(button -> button.getType().equals(AvailableButton.HELP_BUTTON.name()))
                    .map(button -> onButtonSet.apply(button.getIDLong(), button.getUserIDLong()))
                    .ifPresent(button -> {
                        buttons.add(button);
                        createdFromHelp[0] = true;
                    });

            // Retain all component(s) of the message
            if(component != null) buttons.add(component);
        });

        if(!createdFromHelp[0]) {
            buttons.addFirst(onButtonSet.apply(fallbackMessageID, fallbackUserID));
        }

        return Optional.of(buttons)
                .filter(data -> !data.isEmpty()).map(ActionRow::of)
                .map(Collections::singletonList);
    }

    /**
     * Resolve the Discord user ID stored on a feedback button.
     * Falls back to {@code 0} when the plot owner has no linked Discord account.
     */
    private static long resolveFeedbackUserID(@NotNull WebhookEntry entry) {
        if(entry.ownerID() != null) {
            try {
                return Long.parseUnsignedLong(entry.ownerID());
            }
            catch (NumberFormatException ignored) {
                // fall through to live lookup
            }
        }
        try {
            Member member = DiscordPS.getPlugin().getAsDiscordMember(
                Bukkit.getOfflinePlayer(UUID.fromString(entry.ownerUUID())));
            if(member != null) return member.getIdLong();
        }
        catch (RuntimeException ignored) {
            // keep unlinked sentinel
        }
        return 0L;
    }

    /**
     * Filter recent (50 messages) history and filter for sent notification messages,
     * only clearable as configured in <code>config.yml</code>
     *
     * @param threadID THe threadID of the plot
     * @return Rest action to a set of messages ID, empty Optional if none is found.
     */
    @NotNull
    private RestAction<Optional<Set<String>>> findClearableNotification(String threadID) {
        return this.webhook
            .findSentComponents(threadID, true, AvailableComponent.NOTIFICATION)
            .map(components -> components.map(this::mapClearableMessagesID));
    }

    /**
     * Map messages component as what is configured to be clearable per <code>config.yml</code>.
     *
     * @param messages result of {@link ForumWebhook#findSentComponents}
     * @return Set of messages ID that satisfies clearable message, null if none is filtered.
     */
    @Nullable
    private Set<String> mapClearableMessagesID(@NotNull Map<String, Layout> messages) {
        if(!this.plugin.getConfig().getBoolean(PLOT_RECLAIM_CLEAR_NOTIFICATION, true))
            return null;

        List<String> setting = this.plugin.getConfig().getStringList(PLOT_RECLAIM_CLEAR_NOTIFICATION);
        boolean allClearable = setting.isEmpty(); // config enabled it, not as a type whitelists

        Set<String> whitelists = new HashSet<>(setting);
        Set<String> messagesID = new HashSet<>();
        messages.forEach((messageID, layout) -> {
            if(layout.getLayout().size() != 1
                    || !(layout.getLayout().getFirst() instanceof NotificationComponent component))
                return;

            AvailableComponent.NotificationComponent type = component.getNotificationType();

            if(allClearable || (type != null && whitelists.contains(PlotNotification.from(type).getPath())))
                messagesID.add(messageID);
        });

        return messagesID.isEmpty()? null : messagesID;
    }

    /**
     * Send {@link ForumWebhook#deleteMessage(String, String, boolean)}
     * to all given message IDs.
     *
     * @param messagesID Set of Messages ID be deleted
     * @param threadID The thread ID of this data
     * @return A rest action
     */
    @NotNull
    private RestAction<Optional<Void>> clearSentMessages(@NotNull Set<String> messagesID,
                                                         @NotNull String threadID) {
        Iterator<List<String>> partitions = Iterables.partition(messagesID, 100).iterator();
        RestAction<Void> actions = null;

        if (!partitions.hasNext())
            throw new IllegalStateException("Messages ID to clear notification must not be empty");
        while (partitions.hasNext()) {
            List<String> partition = partitions.next();
            List<RestAction<Void>> chunk = partition
                    .stream()
                    .map(messageID -> this.webhook.deleteMessage(threadID, messageID, true))
                    .toList();

            actions = (actions == null)
                    ? RestAction.allOf(chunk).map(_ -> null)
                    : actions.and(RestAction.allOf(chunk));
        }

        return actions.map(Optional::ofNullable);
    }

    /**
     * Figure out owner's mention from plot entry.
     *
     * @param entry The plot entry to get
     * @return Discord mention if the owner has discord account linked,
     *         else will fetch for the owner's minecraft name from UUID
     * @see Bukkit#getOfflinePlayer(UUID)
     */
    private String parseOwnerMention(@NotNull WebhookEntry entry) {
        try {
            UUID ownerUUID = UUID.fromString(entry.ownerUUID());

            return entry.ownerID() != null
                    ? "<@" + entry.ownerID() + '>'
                    : Bukkit.getOfflinePlayer(ownerUUID).getName();
        }
        catch (IllegalArgumentException ignored) {
            return LanguageFile.NULL_LANG;
        }
    }
}
