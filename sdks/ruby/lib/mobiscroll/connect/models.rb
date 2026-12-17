# frozen_string_literal: true

module Mobiscroll
  module Connect
    # OAuth2 token payload returned by the API.
    TokenResponse = Struct.new(:access_token, :token_type, :expires_in, :refresh_token, keyword_init: true) do
      def self.from_h(hash)
        return nil if hash.nil?

        new(
          access_token: hash['access_token'] || hash[:access_token],
          token_type: hash['token_type'] || hash[:token_type],
          expires_in: hash['expires_in'] || hash[:expires_in],
          refresh_token: hash['refresh_token'] || hash[:refresh_token]
        )
      end

      # Overlay `incoming` on top of self, preserving the existing
      # refresh_token if `incoming` omits one.
      def merged_with(incoming)
        return incoming if nil?

        rt = incoming.refresh_token
        rt = refresh_token if rt.nil? || rt.empty?
        TokenResponse.new(
          access_token: incoming.access_token,
          token_type: incoming.token_type || token_type,
          expires_in: incoming.expires_in || expires_in,
          refresh_token: rt
        )
      end

      def to_h
        super.compact
      end
    end

    # A connected account that withheld calendar access on its provider's consent screen.
    BlockedAccount = Struct.new(:provider, :account, keyword_init: true) do
      def self.from_h(hash)
        return nil if hash.nil?

        new(
          provider: hash['provider'] || hash[:provider],
          account: hash['account'] || hash[:account]
        )
      end
    end

    # One connected calendar account.
    #
    # `granted_scopes` are the scopes the provider actually granted, which are not
    # necessarily the ones Connect asked for: Google's consent screen lets the user untick
    # the calendar permission and still complete sign-in.
    #
    # `calendar_permission_granted` is false for exactly those accounts — connected, but
    # no calendars can be read from them until the user reconnects and allows access. It
    # is nil when the question does not apply (Apple and CalDav authenticate with a
    # username and app password) or no scopes were recorded for the account.
    # `sync_state` reports whether the stored credentials still work: 'active', or
    # 'reauth_required' once the provider has rejected them. It answers a different question
    # from `calendar_permission_granted`, which records what was agreed at consent time and
    # never changes afterwards. An account with no observed failure is 'active'. Recovery is
    # the same reconnect — it cannot be repaired server-side.
    # `sync_state` is 'mailbox_unavailable' (Microsoft only, from Connect 1.7.1) when the
    # account signed in but has no mailbox Microsoft will serve, for example a work account
    # without an Exchange Online licence, so it lists no calendars. Reconnecting does not
    # help: the user's IT admin has to give the account a mailbox. It returns to 'active'
    # once the account's calendars can be listed.
    ConnectedAccount = Struct.new(
      :id, :display, :granted_scopes, :calendar_permission_granted, :sync_state, :sync_state_updated_at,
      keyword_init: true
    ) do
      def self.from_h(hash)
        return nil if hash.nil?

        key = 'calendarPermissionGranted'
        granted = hash.key?(key) ? hash[key] : hash[key.to_sym]
        new(
          id: hash['id'] || hash[:id],
          display: hash['display'] || hash[:display],
          granted_scopes: Array(hash['grantedScopes'] || hash[:grantedScopes]),
          calendar_permission_granted: granted,
          sync_state: hash['syncState'] || hash[:syncState] || 'active',
          sync_state_updated_at: hash['syncStateUpdatedAt'] || hash[:syncStateUpdatedAt]
        )
      end
    end

    # Result of Auth#get_connection_status. `connections` is keyed by lowercase
    # provider name to match the API wire form.
    ConnectionStatus = Struct.new(:connections, :limit_reached, keyword_init: true) do
      def self.from_h(hash)
        return new(connections: {}, limit_reached: false) if hash.nil?

        raw = hash['connections'] || hash[:connections] || {}
        connections = raw.each_with_object({}) do |(provider, accounts), acc|
          acc[provider.to_s] = Array(accounts).map { |a| ConnectedAccount.from_h(a) }
        end
        new(connections: connections, limit_reached: hash['limitReached'] || hash[:limitReached] || false)
      end
    end

    DisconnectResponse = Struct.new(:success, :message, keyword_init: true) do
      def self.from_h(hash)
        return nil if hash.nil?

        new(success: hash['success'] || hash[:success], message: hash['message'] || hash[:message])
      end
    end

    RevokeResponse = Struct.new(:success, keyword_init: true) do
      def self.from_h(hash)
        return nil if hash.nil?

        new(success: hash['success'] || hash[:success])
      end
    end

    # A calendar exposed by one of the supported providers. `account` is the connected account
    # it belongs to; `read_only` is true when the authenticated connection cannot write to it.
    Calendar = Struct.new(:provider, :id, :title, :time_zone, :color, :description, :original,
                          :account, :read_only, keyword_init: true) do
      def self.from_h(hash)
        return nil if hash.nil?

        new(
          provider: hash['provider'] || hash[:provider],
          id: hash['id'] || hash[:id],
          title: hash['title'] || hash[:title],
          time_zone: hash['timeZone'] || hash[:timeZone] || hash['time_zone'],
          color: hash['color'] || hash[:color],
          description: hash['description'] || hash[:description],
          original: hash['original'] || hash[:original],
          account: hash['account'] || hash[:account],
          read_only: (hash.key?('readOnly') ? hash['readOnly'] : hash[:readOnly]) == true
        )
      end
    end

    Attendee = Struct.new(:email, :status, :organizer, keyword_init: true) do
      def self.from_h(hash)
        return nil if hash.nil?

        new(
          email: hash['email'] || hash[:email],
          status: hash['status'] || hash[:status],
          organizer: hash['organizer'] || hash[:organizer]
        )
      end

      def to_h
        result = { 'email' => email }
        result['status'] = status unless status.nil?
        result['organizer'] = organizer unless organizer.nil?
        result
      end
    end

    # An event returned by the API. Field set mirrors the Node SDK exactly.
    #
    # `recurring_event_id` is set on an occurrence: the ID of its series. `recurrence` (an
    # EventRecurrence, from version 1.8.0) is set on a series master and nil otherwise. Masters come
    # from lists with `single_events: false`, `event_ids` lookups with `single_events: false`,
    # Events#create, Events#update and webhook deliveries. With `update_mode: 'following'` on an
    # occurrence, Events#update returns the new series, which has a new ID.
    CalendarEvent = Struct.new(
      :provider, :id, :calendar_id, :title, :description, :start, :end_time, :all_day,
      :recurring_event_id, :color, :location, :attendees, :custom, :conference,
      :conference_data, :availability, :privacy, :status, :last_modified, :link, :original, :recurrence,
      keyword_init: true
    ) do
      def self.from_h(hash)
        return nil if hash.nil?

        attendees = hash['attendees'] || hash[:attendees]
        attendees = attendees.map { |a| Attendee.from_h(a) } if attendees.is_a?(Array)
        recurrence = hash['recurrence'] || hash[:recurrence]
        recurrence = recurrence.is_a?(Hash) ? EventRecurrence.from_h(recurrence) : nil

        new(
          provider: hash['provider'] || hash[:provider],
          id: hash['id'] || hash[:id],
          calendar_id: hash['calendarId'] || hash[:calendarId],
          title: hash['title'] || hash[:title],
          description: hash['description'] || hash[:description],
          start: hash['start'] || hash[:start],
          end_time: hash['end'] || hash[:end],
          all_day: hash['allDay'] || hash[:allDay],
          recurring_event_id: hash['recurringEventId'] || hash[:recurringEventId],
          color: hash['color'] || hash[:color],
          location: hash['location'] || hash[:location],
          attendees: attendees,
          custom: hash['custom'] || hash[:custom],
          conference: hash['conference'] || hash[:conference],
          conference_data: hash['conferenceData'] || hash[:conferenceData],
          availability: hash['availability'] || hash[:availability],
          privacy: hash['privacy'] || hash[:privacy],
          status: hash['status'] || hash[:status],
          last_modified: hash['lastModified'] || hash[:lastModified],
          link: hash['link'] || hash[:link],
          original: hash['original'] || hash[:original],
          recurrence: recurrence
        )
      end
    end

    # A recurrence rule to write, as the `recurrence` of Events#create and Events#update. Every field
    # means what the same part of an RFC 5545 `RRULE` means, on every provider; a rule a provider
    # cannot store exactly is rejected with a ValidationError whose `reason` is
    # 'recurrence_unsupported'.
    #
    # `frequency` is one of "DAILY", "WEEKLY", "MONTHLY", "YEARLY" and is required by the API.
    # `count` (number of occurrences) and `until` (last possible date-time, or a date) cannot both
    # be set. `by_day` takes weekday codes ("MO".."SU"); in a MONTHLY or YEARLY rule a code can carry
    # an ordinal, such as "2TU" or "-1FR". `by_set_pos` (from version 1.8.0) picks occurrences from
    # the set the other `by_` fields select in each period, such as [-1] for the last.
    # `week_start` (from version 1.8.0) is the first day of the week, "MO" by default.
    RecurrenceRule = Struct.new(
      :frequency, :interval, :count, :until, :by_day, :by_month_day, :by_month,
      :by_set_pos, :week_start,
      keyword_init: true
    ) do
      def to_wire
        wire = { 'frequency' => frequency }
        wire['interval'] = interval unless interval.nil?
        wire['count'] = count unless count.nil?
        wire['until'] = self[:until] unless self[:until].nil?
        wire['byDay'] = by_day unless by_day.nil?
        wire['byMonthDay'] = by_month_day unless by_month_day.nil?
        wire['byMonth'] = by_month unless by_month.nil?
        wire['bySetPos'] = by_set_pos unless by_set_pos.nil?
        wire['weekStart'] = week_start unless week_start.nil?
        wire
      end
    end

    # Paginated response from Events#list. `info` is a Hash of provider name (String) => message
    # String, one per provider queried for the page: whether it returned events, or its error. With
    # `event_ids`, a calendar no connected account can read is its provider's error (that
    # calendar's ids are then left out of `events`). Connect sends it in every response from 1.8.0
    # on; nil when absent (an older server).
    EventsListResponse = Struct.new(:events, :page_size, :next_page_token, :info, keyword_init: true) do
      def self.from_h(hash)
        return new(events: [], page_size: nil, next_page_token: nil, info: nil) if hash.nil?

        events = (hash['events'] || hash[:events] || []).map { |e| CalendarEvent.from_h(e) }
        new(
          events: events,
          page_size: hash['pageSize'] || hash[:pageSize],
          next_page_token: hash['nextPageToken'] || hash[:nextPageToken],
          info: hash['info'] || hash[:info]
        )
      end
    end

    # The channel details returned by Webhooks#subscribe_webhook. `resource_id` is
    # present for Google; `expiration` is an ISO date string, present for some providers.
    WebhookSubscription = Struct.new(:channel_id, :resource_id, :expiration, keyword_init: true) do
      def self.from_h(hash)
        return nil if hash.nil?

        new(
          channel_id: hash['channelId'] || hash[:channelId],
          resource_id: hash['resourceId'] || hash[:resourceId],
          expiration: hash['expiration'] || hash[:expiration]
        )
      end
    end

    # Response from Webhooks#subscribe_webhook. `single_events` is the mode the channel was created
    # with (false is series mode, true is every occurrence); nil when the response does not carry
    # it, which is unknown, not series mode.
    SubscribeWebhookResponse = Struct.new(
      :success, :provider, :subscription, :server_webhook_url, :channel_id, :single_events,
      keyword_init: true
    ) do
      def self.from_h(hash)
        return nil if hash.nil?

        new(
          success: hash['success'] || hash[:success],
          provider: hash['provider'] || hash[:provider],
          subscription: WebhookSubscription.from_h(hash['subscription'] || hash[:subscription]),
          server_webhook_url: hash['serverWebhookUrl'] || hash[:serverWebhookUrl],
          channel_id: hash['channelId'] || hash[:channelId],
          single_events: hash.fetch('singleEvents') { hash[:singleEvents] }
        )
      end
    end

    # A changed event in a webhook delivery: every CalendarEvent field plus `change_type`
    # ('created', 'updated' or 'deleted'). `conference` is the raw Hash as delivered (Events#list
    # returns a join-URL String instead). Deleted placeholders lack `original` (and, in deliveries
    # sent before Connect 1.6.1, `calendar_id`); rely only on `id`, `provider`, `calendar_id`,
    # `change_type`. A series master has `recurrence`, as in Events#list; a deleted master has none (nil).
    # `recurrence` is the last member, so the members of 1.7.x keep their order.
    WebhookEvent = Struct.new(*(CalendarEvent.members - [:recurrence]), :change_type, :recurrence,
                              keyword_init: true) do
      def self.from_h(hash)
        return nil if hash.nil?

        new(**CalendarEvent.from_h(hash).to_h, change_type: hash['changeType'] || hash[:changeType])
      end
    end

    # `metadata` of a webhook delivery.
    WebhookDeliveryMetadata = Struct.new(:channel_id, :event_count, :is_initial_sync, keyword_init: true) do
      def self.from_h(hash)
        return nil if hash.nil?

        key = 'isInitialSync'
        new(
          channel_id: hash['channelId'] || hash[:channelId],
          event_count: hash['eventCount'] || hash[:eventCount],
          is_initial_sync: hash.key?(key) ? hash[key] : hash[key.to_sym]
        )
      end
    end

    # A verified webhook delivery, returned by Webhooks#verify_webhook. `change_type` is
    # 'created', 'updated', 'deleted' or 'mixed'; `timestamp` is the ISO 8601 time Connect
    # processed the change.
    WebhookDelivery = Struct.new(
      :provider, :user_id, :calendar_id, :events, :change_type, :timestamp, :metadata, keyword_init: true
    ) do
      def self.from_h(hash)
        return nil if hash.nil?

        metadata = hash['metadata'] || hash[:metadata]
        new(
          provider: hash['provider'] || hash[:provider],
          user_id: hash['userId'] || hash[:userId],
          calendar_id: hash['calendarId'] || hash[:calendarId],
          events: Array(hash['events'] || hash[:events]).filter_map { |e| WebhookEvent.from_h(e) if e.is_a?(Hash) },
          change_type: hash['changeType'] || hash[:changeType],
          timestamp: hash['timestamp'] || hash[:timestamp],
          metadata: metadata.is_a?(Hash) ? WebhookDeliveryMetadata.from_h(metadata) : nil
        )
      end
    end

    # Response from Webhooks#unsubscribe_webhook. `success` is true whenever the local
    # mapping was removed, even if the provider-side unsubscribe itself failed — `message`
    # explains what happened in that case.
    UnsubscribeWebhookResponse = Struct.new(:success, :message, keyword_init: true) do
      def self.from_h(hash)
        return nil if hash.nil?

        new(success: hash['success'] || hash[:success], message: hash['message'] || hash[:message])
      end
    end
  end
end
