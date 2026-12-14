#!/usr/bin/env ruby
# frozen_string_literal: true

# IMP-13 (1.8.0) live check for the Ruby SDK: `events.update` with `nil` removes the value of a field.
#
# Drives a RUNNING Connect on localhost through the SDK, on a CalDAV calendar you name (use a throwaway one):
#   1. events.create with title, description, location, custom, availability, privacy, status and conference set
#   2. events.update with only a new title        -> every other field keeps its value
#   3. events.update with nil on the nine fields  -> the values are removed / reset (the same call worked in 1.7.x)
#   4. events.delete, then a read that must not find the event
# Each step is read back with events.list. The event is deleted even when a check fails.
#
# Usage (from sdks/ruby, gems installed with `bundle install`):
#   CONNECT_TOKEN=<token> bundle exec ruby ../../scripts/imp13/ruby.rb --calendar='<caldav calendar id>' [--base=http://localhost:3000/api]
# The token is read from the environment, never printed or written. Hosts other than localhost are refused.
# Not checked here: the provider's own app, attendees (none on the event).

require 'json'
require 'time'
require 'mobiscroll/connect'

def opt(name, default = nil)
  arg = ARGV.find { |a| a.start_with?("--#{name}=") }
  arg ? arg[(name.length + 3)..] : default
end

def die(message)
  warn message
  exit 2
end

token = ENV.fetch('CONNECT_TOKEN', nil)
calendar = opt('calendar')
base = opt('base', 'http://localhost:3000/api').sub(%r{/+\z}, '')
provider = opt('provider', 'caldav')
die 'Set CONNECT_TOKEN in the environment.' unless token && !token.empty?
die '--calendar=<calendarId> is required.' unless calendar
die "Refusing #{base}: only localhost." unless base.match?(%r{\Ahttps?://(localhost|127\.0\.0\.1)(:\d+)?(/|\z)})

client = Mobiscroll::Connect::Client.new(client_id: 'imp13', client_secret: 'imp13',
                                         redirect_uri: 'http://localhost/cb', base_url: base)
client.set_credentials(Mobiscroll::Connect::TokenResponse.new(access_token: token, token_type: 'Bearer', expires_in: 3600))

title = "zz-sdk-ruby #{Time.now.to_i.to_s(36)}"
window = { start: '2027-02-20T00:00:00Z', end: '2027-05-01T00:00:00Z' }

def blank(value)
  value.nil? || (value.respond_to?(:empty?) && value.empty?) ? nil : value
end

def iso(value)
  value && Time.parse(value.to_s).utc.iso8601
end

def snap(event)
  return nil unless event

  custom = blank(event.custom)
  {
    title: blank(event.title), description: blank(event.description), location: blank(event.location),
    start: iso(event.start), end: iso(event.end_time),
    custom: custom && JSON.generate(custom.sort.to_h),
    availability: event.availability, privacy: event.privacy, status: event.status,
    conference: blank(event.conference) || blank((event.conference_data || {})['url'])
  }
end

def read(client, provider, calendar, window, id)
  r = client.events.list(**window, calendar_ids: { provider => [calendar] }, single_events: false, page_size: 100)
  snap(r.events.find { |e| e.id == id })
end

$fails = 0
def check(name, got, want)
  ok = got == want
  $fails += 1 unless ok
  puts "  #{ok ? 'ok  ' : 'FAIL'} #{name.to_s.ljust(14)} #{got.nil? ? '-' : got}#{ok ? '' : "   (expected #{want.nil? ? '-' : want})"}"
end

id = nil
begin
  created = client.events.create(
    provider: provider, calendar_id: calendar, title: title, description: 'zz description', location: 'zz location',
    start: '2027-03-01T10:00:00Z', end: '2027-03-01T11:00:00Z', custom: { k1: 'one', k2: 'two' },
    availability: 'free', privacy: 'private', status: 'tentative', conference: 'https://example.com/zz-conn-meeting'
  )
  id = created.id
  before = read(client, provider, calendar, window, id)
  puts "created #{id}"

  puts "\nupdate with only a new title: every other field keeps its value"
  client.events.update(provider: provider, calendar_id: calendar, event_id: id, title: "#{title} renamed")
  kept = read(client, provider, calendar, window, id)
  check(:title, kept[:title], "#{title} renamed")
  before.each_key { |f| check(f, kept[f], before[f]) unless f == :title }

  puts "\nupdate with nil on title, description, location, attendees, custom, availability, privacy, status, conference"
  client.events.update(provider: provider, calendar_id: calendar, event_id: id,
                       title: nil, description: nil, location: nil, attendees: nil, custom: nil,
                       availability: nil, privacy: nil, status: nil, conference: nil)
  after = read(client, provider, calendar, window, id)
  check(:title, after[:title], nil)
  check(:description, after[:description], nil)
  check(:location, after[:location], nil)
  check(:custom, after[:custom], nil)
  check(:availability, after[:availability], 'busy')
  check(:privacy, after[:privacy], 'public')
  check(:status, after[:status], 'confirmed')
  check(:conference, after[:conference], nil)
  check(:start, after[:start], before[:start])
  check(:end, after[:end], before[:end])
rescue StandardError => e
  $fails += 1
  warn "ERROR #{e.class} #{e.message}"
ensure
  if id
    begin
      client.events.delete(provider: provider, calendar_id: calendar, event_id: id)
    rescue StandardError => e
      $fails += 1
      warn "cleanup failed: #{e.message}"
    end
    gone = begin
      read(client, provider, calendar, window, id)
    rescue StandardError
      :unreadable
    end
    check(:deleted, gone.nil? ? 'gone' : 'still there', 'gone')
  end
end

puts $fails.positive? ? "\n#{$fails} FAIL" : "\nall ok"
exit($fails.positive? ? 1 : 0)
