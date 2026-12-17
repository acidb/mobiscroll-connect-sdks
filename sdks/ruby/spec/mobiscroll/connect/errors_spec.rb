# frozen_string_literal: true

require 'spec_helper'
require 'support/mock_server'

RSpec.describe 'Error mapping' do
  # No refresh_token so 401 is surfaced immediately without triggering a refresh attempt
  let(:client) { MockServer.client_with_access_token_only }
  let(:events_url) { "#{MockServer::BASE_URL}/events" }

  shared_examples 'raises correct error' do |status, error_class|
    it "raises #{error_class} for HTTP #{status}" do
      WebMock.stub_request(:get, "#{MockServer::BASE_URL}/events")
             .to_return(
               status: status,
               body: JSON.generate({ 'message' => 'error message' }),
               headers: { 'Content-Type' => 'application/json' }
             )

      expect { client.events.list }.to raise_error(error_class)
    end
  end

  include_examples 'raises correct error', 401, Mobiscroll::Connect::AuthenticationError
  include_examples 'raises correct error', 403, Mobiscroll::Connect::AuthenticationError
  include_examples 'raises correct error', 404, Mobiscroll::Connect::NotFoundError
  include_examples 'raises correct error', 400, Mobiscroll::Connect::ValidationError
  include_examples 'raises correct error', 422, Mobiscroll::Connect::ValidationError
  include_examples 'raises correct error', 500, Mobiscroll::Connect::ServerError
  include_examples 'raises correct error', 503, Mobiscroll::Connect::ServerError

  it 'raises CalendarPermissionError for a 403 that names the missing permission' do
    WebMock.stub_request(:get, "#{MockServer::BASE_URL}/events")
           .to_return(
             status: 403,
             body: JSON.generate(
               'error' => 'Forbidden',
               'code' => 'calendar_permission_required',
               'message' => 'No connected account has calendar access',
               'accounts' => [{ 'provider' => 'google', 'account' => 'withheld@gmail.com' }]
             ),
             headers: { 'Content-Type' => 'application/json' }
           )

    expect { client.events.list }.to raise_error(Mobiscroll::Connect::CalendarPermissionError) do |err|
      # Still an AuthenticationError, so existing rescue clauses keep working.
      expect(err).to be_a(Mobiscroll::Connect::AuthenticationError)
      expect(err.code).to eq('CALENDAR_PERMISSION_REQUIRED')
      expect(err.accounts.map(&:account)).to eq(['withheld@gmail.com'])
    end
  end

  it 'leaves a plain 403 as a generic AuthenticationError' do
    WebMock.stub_request(:get, "#{MockServer::BASE_URL}/events")
           .to_return(
             status: 403,
             body: JSON.generate('message' => 'Write access denied for current scope'),
             headers: { 'Content-Type' => 'application/json' }
           )

    expect { client.events.list }.to raise_error(Mobiscroll::Connect::AuthenticationError) do |err|
      expect(err).not_to be_a(Mobiscroll::Connect::CalendarPermissionError)
    end
  end

  it 'raises RateLimitError for 429 with retry_after' do
    WebMock.stub_request(:get, "#{MockServer::BASE_URL}/events")
           .to_return(
             status: 429,
             body: JSON.generate({ 'message' => 'rate limited' }),
             headers: { 'Content-Type' => 'application/json', 'Retry-After' => '60' }
           )

    expect { client.events.list }.to raise_error(Mobiscroll::Connect::RateLimitError) do |err|
      expect(err.retry_after).to eq(60)
    end
  end

  it 'extracts details from ValidationError' do
    WebMock.stub_request(:get, "#{MockServer::BASE_URL}/events")
           .to_return(
             status: 400,
             body: JSON.generate({ 'message' => 'bad input', 'details' => { 'field' => 'start' } }),
             headers: { 'Content-Type' => 'application/json' }
           )

    expect { client.events.list }.to raise_error(Mobiscroll::Connect::ValidationError) do |err|
      expect(err.details).to eq({ 'field' => 'start' })
    end
  end

  it 'sets reason on ValidationError from a String code, and leaves it nil otherwise' do
    reason_for = lambda do |body|
      WebMock.stub_request(:get, "#{MockServer::BASE_URL}/events")
             .to_return(status: 400, body: JSON.generate(body), headers: { 'Content-Type' => 'application/json' })
      begin
        client.events.list
      rescue Mobiscroll::Connect::ValidationError => e
        [e.reason, e.code]
      end
    end

    expect(reason_for.call({ 'message' => 'bad rule', 'code' => 'recurrence_unsupported' }))
      .to eq(%w[recurrence_unsupported VALIDATION_ERROR])
    expect(reason_for.call({ 'message' => 'bad input' })).to eq([nil, 'VALIDATION_ERROR'])
    expect(reason_for.call({ 'message' => 'bad input', 'code' => 400 })).to eq([nil, 'VALIDATION_ERROR'])
  end

  it 'keeps the ValidationError constructor backward compatible' do
    error = Mobiscroll::Connect::ValidationError.new('bad', details: { 'a' => 1 })

    expect(error.reason).to be_nil
    expect(Mobiscroll::Connect::ValidationError.new.message).to eq('Validation failed')
    expect(Mobiscroll::Connect::ValidationError.new('x', reason: 'recurrence_invalid').reason)
      .to eq('recurrence_invalid')
  end

  it 'sets status_code on ServerError' do
    WebMock.stub_request(:get, "#{MockServer::BASE_URL}/events")
           .to_return(
             status: 502,
             body: JSON.generate({ 'message' => 'bad gateway' }),
             headers: { 'Content-Type' => 'application/json' }
           )

    expect { client.events.list }.to raise_error(Mobiscroll::Connect::ServerError) do |err|
      expect(err.status_code).to eq(502)
    end
  end

  it 'raises NetworkError on connection failure' do
    WebMock.stub_request(:get, "#{MockServer::BASE_URL}/events")
           .to_raise(Faraday::ConnectionFailed.new('connection refused'))

    expect { client.events.list }.to raise_error(Mobiscroll::Connect::NetworkError)
  end

  it 'error classes are all subclasses of Mobiscroll::Connect::Error' do
    [
      Mobiscroll::Connect::AuthenticationError,
      Mobiscroll::Connect::NotFoundError,
      Mobiscroll::Connect::ValidationError,
      Mobiscroll::Connect::RateLimitError,
      Mobiscroll::Connect::ServerError,
      Mobiscroll::Connect::NetworkError
    ].each do |klass|
      expect(klass.ancestors).to include(Mobiscroll::Connect::Error)
    end
  end
end
