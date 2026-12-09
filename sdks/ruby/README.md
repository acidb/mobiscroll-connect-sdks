# Mobiscroll Connect Ruby SDK

Ruby client for [Mobiscroll Connect](https://mobiscroll.com/connect), the calendar connectivity layer for scheduling products — Google Calendar, Microsoft Outlook, Apple Calendar and CalDAV through one API. Backend only — works with your own UI.

[![RubyGems](https://img.shields.io/gem/v/mobiscroll-connect?label=RubyGems)](https://rubygems.org/gems/mobiscroll-connect)

**[RubyGems](https://rubygems.org/gems/mobiscroll-connect)** · **[Documentation](https://mobiscroll.com/docs/connect/ruby-sdk)** · **[Changelog](https://github.com/acidb/mobiscroll-connect-sdks/blob/main/sdks/ruby/CHANGELOG.md)** · **[Source](https://github.com/acidb/mobiscroll-connect-sdks/tree/main/sdks/ruby)**

## Installation

Add to your `Gemfile`:

```ruby
gem 'mobiscroll-connect', '~> 1.0'
```

Or install directly:

```bash
gem install mobiscroll-connect
```

## Quick start

```ruby
require 'mobiscroll-connect'

client = Mobiscroll::Connect::Client.new(
  client_id:     ENV['MOBISCROLL_CLIENT_ID'],
  client_secret: ENV['MOBISCROLL_CLIENT_SECRET'],
  redirect_uri:  'https://yourapp.com/oauth/callback'
)
```

## OAuth flow

### 1. Generate the authorization URL

```ruby
url = client.auth.generate_auth_url(
  user_id:   'user-123',
  lng:       'es', # optional: Connect page language, see https://mobiscroll.com/docs/connect/localization#supported-languages
  theme:     'dark', # optional: Connect page color scheme, 'light' | 'dark' | 'auto'
  providers: [
    Mobiscroll::Connect::Provider::GOOGLE,
    Mobiscroll::Connect::Provider::MICROSOFT
  ]
)
# Redirect the user to `url`
```

### 2. Exchange the code for tokens

```ruby
# In your /oauth/callback handler:
tokens = client.auth.get_token(params[:code])
# tokens.access_token, tokens.refresh_token, tokens.expires_in
```

### 3. Restore credentials on subsequent requests

```ruby
client.set_credentials(
  Mobiscroll::Connect::TokenResponse.new(
    access_token:  session[:access_token],
    refresh_token: session[:refresh_token],
    token_type:    'Bearer'
  )
)
```

### 4. Check connection status

```ruby
status = client.auth.get_connection_status
status.connections.each do |provider, accounts|
  accounts.each do |a|
    puts "#{provider}: #{a.display}"
    # Google's consent screen lets the user untick the calendar permission and still
    # finish signing in. Such an account is connected but lists no calendars.
    puts "  #{a.id} must reconnect and allow calendar access" if a.calendar_permission_granted == false
  end
end
```

### 5. Disconnect a provider

Disconnect one account (its `id` from `get_connection_status`), or every account of a provider. This stops the account's webhook subscriptions and deletes its provider credentials; it does not revoke the user's Connect tokens.

```ruby
client.auth.disconnect(provider: Mobiscroll::Connect::Provider::GOOGLE, account: 'user@gmail.com')
client.auth.disconnect(provider: Mobiscroll::Connect::Provider::MICROSOFT)
```

### 6. Revoke tokens

`revoke` revokes the whole grant: every Connect access and refresh token of the user. It does not disconnect calendar accounts or stop webhooks, so to remove a user entirely, disconnect each provider first (that needs a valid access token), then revoke.

```ruby
client.auth.revoke                       # stored refresh token, else access token; clears the stored credentials
client.auth.revoke(stored_refresh_token) # a token you pass; stored credentials are kept
```

It returns a `RevokeResponse` with `success: true` for any token, including an unknown or already revoked one. With no argument and no stored credentials it raises `ValidationError` without making a request.

## Token refresh

The SDK automatically refreshes expired access tokens. When a request returns 401 and a `refresh_token` is available, the SDK:

1. Calls `POST /oauth/token` with `grant_type=refresh_token` (exactly once).
2. Retries the original request with the new token.
3. Raises `AuthenticationError` if the refresh also fails.

Concurrent 401s share a single in-flight refresh — only one `POST /oauth/token` is ever issued per `Client` instance at a time.

**Running more than one instance.** The single in-flight refresh above is per `Client` instance. The SDK does not coordinate across processes — separate containers, cluster workers or serverless invocations each refresh from the tokens they hold in memory. Connect accepts concurrent refreshes of the same token, but refreshing with a copy that is two or more refreshes out of date revokes the user's authorization. Persist refreshed tokens to storage every instance reads, and call `client.set_credentials(...)` with the current tokens when a process starts a job or handles a request. See [Refreshing from several instances](https://mobiscroll.com/docs/connect/api/oauth#concurrent-refresh).

To persist refreshed tokens (e.g., back to a session or database):

```ruby
client.on_tokens_refreshed do |tokens|
  session[:access_token]  = tokens.access_token
  session[:refresh_token] = tokens.refresh_token if tokens.refresh_token
end
```

## Calendars

```ruby
calendars = client.calendars.list
calendars.each do |cal|
  puts "#{cal.provider} / #{cal.title} (#{cal.id})"
end
```

## Events

### List events

```ruby
result = client.events.list(
  start:         '2024-01-01T00:00:00Z',
  end:           '2024-03-31T23:59:59Z',
  page_size:     50,
  single_events: true,
  calendar_ids:  { 'google' => ['primary'] }
)
result.events.each { |e| puts e.title }
# result.next_page_token for pagination
```

`event_ids` returns only the given events, as event ids per provider and calendar id (at most 40), and cannot be combined with `calendar_ids`. With `single_events: false` each id returns the event itself, in the order of the ids, without a time window; with `single_events: true` it returns what the list returns for that id between `start` and `end`. Ids that no longer exist are left out. `result.info`, when present, maps a provider name to a message about a provider that could not be read, or about calendars no connected account can read. `include_cancelled: true`, with `single_events: true`, also returns the deleted occurrences of series that still exist, as events with `status` `'cancelled'`.

```ruby
result = client.events.list(
  event_ids:     { 'google' => { 'ana@example.com' => %w[abc123 def456] } },
  single_events: false
)
```

### Create an event

```ruby
event = client.events.create(
  provider:    Mobiscroll::Connect::Provider::GOOGLE,
  calendar_id: 'primary',
  title:       'Team Meeting',
  start:       '2024-02-01T10:00:00Z',
  end:         '2024-02-01T11:00:00Z',
  description: 'Quarterly review',
  recurrence:  Mobiscroll::Connect::RecurrenceRule.new(
    frequency: 'WEEKLY',
    interval:  1,
    count:     10
  )
)
puts event.id
```

### Update an event

```ruby
client.events.update(
  provider:    'google',
  calendar_id: 'primary',
  event_id:    'evt-123',
  title:       'Updated Title',
  update_mode: 'this'
)
```

### Recurring events

Set `recurrence` to create a series: a `RecurrenceRule`, or a Hash with the API's field names (`byDay`, `bySetPos`) or their snake_case forms (`by_day`, `by_set_pos`), with String or Symbol keys; when a Hash has both forms of a field, the API's name wins, and your Hash is not modified. Every field means what the same part of an RFC 5545 `RRULE` means, on every provider; `week_start` and `by_set_pos` are available, and `by_day` takes an ordinal in a monthly or yearly rule (`2TU`, `-1FR`).

```ruby
series = client.events.create(
  provider:    'google',
  calendar_id: 'primary',
  title:       'Review',
  start:       '2027-03-09T10:00:00Z',
  end:         '2027-03-09T11:00:00Z',
  # last weekday of the month
  recurrence:  { frequency: 'MONTHLY', by_day: %w[MO TU WE TH FR], by_set_pos: [-1] }
)

# the same rule as a RecurrenceRule
rule = Mobiscroll::Connect::RecurrenceRule.new(
  frequency: 'MONTHLY', by_day: %w[MO TU WE TH FR], by_set_pos: [-1], week_start: 'MO'
)

puts series.recurrence.exceptions.inspect # [] until an occurrence is deleted or changed
```

A series master (from `events.list(single_events: false)`, `event_ids` with `single_events: false`, `create`, `update` and webhook deliveries) has `recurrence`, an `EventRecurrence` with the rule's fields in snake_case and two read-only fields: `exceptions`, the original start of every deleted or changed occurrence (Strings such as `'20270427T080000Z'`, not parsed, `[]` when none), and `lossy`, `true` when the rule has a part no field describes. `frequency` is `nil` for a rule repeating more often than daily. Occurrences have no `recurrence` (it is `nil`); their `recurring_event_id` names the series.

On `events.update`, `recurrence` replaces the whole rule, leaving the keyword out keeps the rule, and `nil` removes it (the series becomes a single event). The keyword has to be present: `recurrence: nil` is sent as JSON `null`, while an update without the keyword sends no `recurrence` at all. A returned `EventRecurrence` can be sent back as it is. `update_mode: 'following'` on an occurrence splits the series and returns the new series, with a new ID.

```ruby
client.events.update(
  provider:    'google',
  calendar_id: 'primary',
  event_id:    series.id,
  recurrence:  nil
)
```

A rule that breaks RFC 5545, or that the calendar provider cannot store exactly, raises `ValidationError` with `reason` set to `'recurrence_invalid'` or `'recurrence_unsupported'`.

### Delete an event

```ruby
client.events.delete(
  provider:    'google',
  calendar_id: 'primary',
  event_id:    'evt-123',
  delete_mode: 'all'
)
```

## Webhooks

### Subscribe to calendar change notifications

Pass the calendar's real ID from `calendars.list`; an alias such as `primary` creates a duplicate subscription. A `channel_id` you supply that another user already holds is rejected with `Mobiscroll::Connect::Error` (HTTP 409).

```ruby
result = client.webhooks.subscribe_webhook(
  provider:    Mobiscroll::Connect::Provider::GOOGLE,
  calendar_id: 'work@company.com'
)
puts result.channel_id
puts result.server_webhook_url
```

`single_events: false` creates the channel in series mode: a changed recurring series is delivered as its master event, followed by its edited occurrences, instead of every occurrence. `true` delivers every occurrence on a Google calendar; Outlook, iCloud and CalDAV deliver the series master only. When omitted, the channel keeps the mode of the subscription it replaces, otherwise the application's setting applies. `result.single_events` is the mode the channel was created with.

```ruby
result = client.webhooks.subscribe_webhook(
  provider:      'google',
  calendar_id:   'work@company.com',
  single_events: false
)
```

### Unsubscribe

Connect replaces the channel ID when it renews a subscription, so use the current one from the latest delivery's `metadata.channel_id`.

```ruby
client.webhooks.unsubscribe_webhook(
  provider:    'google',
  channel_id:  result.channel_id,
  resource_id: result.subscription.resource_id
)
```

### Verify webhook deliveries

Every delivery to your webhook URL is signed. `verify_webhook` checks the signature and the timestamp, then returns the parsed `WebhookDelivery`, or raises `WebhookVerificationError`. Pass the **raw** request body: a JSON body parser that runs first changes the bytes and every check fails.

```ruby
post '/webhooks/mobiscroll' do
  begin
    delivery = client.webhooks.verify_webhook(request.body.read, request.env)
  rescue Mobiscroll::Connect::WebhookVerificationError => e
    # 503 lets Connect retry when the keys could not be loaded; 401 is final.
    halt(e.reason == 'no_public_keys' ? 503 : 401)
  end
  handle_delivery(delivery)
  status 204
end
```

Each event's `conference` is exactly what the delivery carried, not the join-URL string `events.list` returns: a Hash with the keys `url`, `provider`, `meetingProvider` and `data` (as sent, camelCase), or nil when absent. `conference_data` is the delivery's `conferenceData` (Connect 1.6.1 and later), the same object `events.list` returns, passed through unchanged. A series master in a delivery has `recurrence`, as in `events.list`; a deleted master has none (`nil`).

`headers` can be a Hash with any key casing, a Rack env (`HTTP_WEBHOOK_ID` keys), or Rails' `request.headers` (pass `request.raw_post` as the body in Rails).

The public keys are fetched from `https://connect.mobiscroll.com/.well-known/webhook-keys` on the first delivery and cached for the whole process as the endpoint's `Cache-Control` allows. If no signature matches, the keys are fetched again (at most once a minute) before the delivery is rejected, so key rotations need no action on your side.

If your handler cannot make outbound requests, pin the key. `webhook_public_key` is used only when the keys endpoint cannot be reached; it stops working when Mobiscroll retires that key, so you must replace it on every rotation.

```ruby
client = Mobiscroll::Connect::Client.new(
  client_id:          ENV['MOBISCROLL_CLIENT_ID'],
  client_secret:      ENV['MOBISCROLL_CLIENT_SECRET'],
  redirect_uri:       ENV['MOBISCROLL_REDIRECT_URI'],
  webhook_public_key: ENV['MOBISCROLL_WEBHOOK_PUBLIC_KEY'] # whpk_...
)
```

To check against keys you supply, with no fetching, call `Mobiscroll::Connect.verify_webhook_signature(raw_body, headers, ['whpk_...'])`. It raises `WebhookVerificationError` and returns `nil`. See [Verifying deliveries](https://mobiscroll.com/docs/connect/api/webhooks#verifying-deliveries).

## Error handling

All errors are subclasses of `Mobiscroll::Connect::Error`:

```ruby
begin
  client.calendars.list
rescue Mobiscroll::Connect::AuthenticationError => e
  puts "Auth failed: #{e.message}"
rescue Mobiscroll::Connect::RateLimitError => e
  puts "Rate limited — retry after #{e.retry_after}s"
rescue Mobiscroll::Connect::ValidationError => e
  puts "Bad request: #{e.message}, details: #{e.details}"
  puts e.reason # the API's error code when it sends one, e.g. 'recurrence_invalid', else nil
rescue Mobiscroll::Connect::NotFoundError
  puts 'Resource not found'
rescue Mobiscroll::Connect::ServerError => e
  puts "Server error #{e.status_code}"
rescue Mobiscroll::Connect::NetworkError => e
  puts "Network error: #{e.message}"
rescue Mobiscroll::Connect::Error => e
  puts "SDK error: #{e.message} (#{e.code})"
end
```

| Error class | HTTP status | Extra attributes |
|---|---|---|
| `AuthenticationError` | 401, 403 | — |
| `ValidationError` | 400, 422 | `details`, `reason` |
| `NotFoundError` | 404 | — |
| `RateLimitError` | 429 | `retry_after` (seconds) |
| `ServerError` | 5xx | `status_code` |
| `NetworkError` | transport | `cause` |
| `WebhookVerificationError` | — (from `verify_webhook`) | `reason` |

`ValidationError#reason` is the API's error code when it sends one, such as `recurrence_invalid`; `code` stays `'VALIDATION_ERROR'`.

## Minimal demo app

See [`minimal-app/`](minimal-app/) for a Sinatra web app demonstrating the full OAuth flow. Run it with:

```bash
cd minimal-app
bundle install
cp .env.example .env
bundle exec rackup -p 8080
```

## Development

```bash
bundle install
bundle exec rspec        # tests
bundle exec rubocop      # lint
gem build mobiscroll-connect.gemspec
```

## License

MIT. See [LICENSE](LICENSE).
