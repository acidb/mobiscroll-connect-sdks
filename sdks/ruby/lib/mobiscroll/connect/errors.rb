# frozen_string_literal: true

module Mobiscroll
  module Connect
    class Error < StandardError
      attr_reader :code

      def initialize(message = nil, code: nil)
        super(message)
        @code = code
      end
    end

    class AuthenticationError < Error
      def initialize(message = 'Authentication failed')
        super(message, code: 'AUTHENTICATION_ERROR')
      end
    end

    # Raised when no connected account has the calendar access the request needs.
    #
    # The user completed sign-in but did not grant the calendar permission — Google's
    # consent screen presents it as a separate checkbox. This cannot be repaired
    # server-side, because providers only issue permissions at consent time: the
    # accounts in +accounts+ have to run the connect flow again and allow access.
    #
    # Subclasses AuthenticationError, so existing rescue clauses keep working.
    class CalendarPermissionError < AuthenticationError
      # Array of BlockedAccount structs that must reconnect.
      attr_reader :accounts

      def initialize(message = 'No connected account has calendar access', accounts: [])
        super(message)
        @code = 'CALENDAR_PERMISSION_REQUIRED'
        @accounts = accounts
      end
    end

    class NotFoundError < Error
      def initialize(message = 'Resource not found')
        super(message, code: 'NOT_FOUND_ERROR')
      end
    end

    # Raised on 400/422 responses. `details` carries field-level errors.
    #
    # `reason` is the API's error code, when the response has one: 'recurrence_invalid' (the
    # recurrence rule breaks RFC 5545) or 'recurrence_unsupported' (the calendar provider cannot
    # store the rule); nil otherwise. `code` stays 'VALIDATION_ERROR'.
    class ValidationError < Error
      attr_reader :details, :reason

      def initialize(message = 'Validation failed', details: nil, reason: nil)
        super(message, code: 'VALIDATION_ERROR')
        @details = details
        @reason = reason
      end
    end

    class RateLimitError < Error
      attr_reader :retry_after

      def initialize(message = 'Rate limit exceeded', retry_after: nil)
        super(message, code: 'RATE_LIMIT_ERROR')
        @retry_after = retry_after
      end
    end

    class ServerError < Error
      attr_reader :status_code

      def initialize(message = 'Server error', status_code: nil)
        super(message, code: 'SERVER_ERROR')
        @status_code = status_code
      end
    end

    class NetworkError < Error
      attr_reader :cause

      def initialize(message = 'Network error', cause: nil)
        super(message, code: 'NETWORK_ERROR')
        @cause = cause
      end
    end

    # Raised when a webhook delivery fails verification. Do not process it. Respond with 503
    # when +reason+ is 'no_public_keys' (the keys could not be fetched, so Connect retries) and
    # with 401 otherwise.
    #
    # +reason+ is one of 'missing_headers', 'invalid_timestamp', 'timestamp_out_of_tolerance',
    # 'no_public_keys', 'no_matching_signature' or 'invalid_payload'.
    class WebhookVerificationError < Error
      attr_reader :reason

      def initialize(message = 'Webhook verification failed', reason: nil)
        super(message, code: 'WEBHOOK_VERIFICATION_ERROR')
        @reason = reason
      end
    end

    # Maps an HTTP response (status + body hash + headers) to the matching
    # typed error. Returns nil for 2xx responses.
    def self.map_response_error(status, body, headers)
      message = body.is_a?(Hash) ? (body['message'] || body[:message]) : nil
      message ||= "HTTP #{status}"

      case status
      when 401, 403
        # A 403 the caller can act on: the account connected but never granted
        # calendar access, so it is raised as its own type naming the accounts.
        hash = body.is_a?(Hash) ? body : {}
        if status == 403 && (hash['code'] || hash[:code]) == 'calendar_permission_required'
          raw = hash['accounts'] || hash[:accounts]
          CalendarPermissionError.new(message, accounts: Array(raw).filter_map { |a| BlockedAccount.from_h(a) })
        else
          AuthenticationError.new(message)
        end
      when 404
        NotFoundError.new(message)
      when 400, 422
        details = body.is_a?(Hash) ? (body['details'] || body[:details]) : nil
        reason = body.is_a?(Hash) ? (body['code'] || body[:code]) : nil
        ValidationError.new(message, details: details, reason: reason.is_a?(String) ? reason : nil)
      when 429
        retry_after = headers && (headers['retry-after'] || headers['Retry-After'])
        retry_after_int = retry_after&.to_i
        RateLimitError.new(message, retry_after: retry_after_int)
      when 500..599
        ServerError.new(message, status_code: status)
      end
    end
  end
end
