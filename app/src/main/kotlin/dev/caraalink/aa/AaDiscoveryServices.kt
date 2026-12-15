@file:Suppress("MagicNumber")

package dev.caraalink.aa

/** Per-service builders for [AaServiceDiscovery.build]; one function per advertised service. */
internal object AaDiscoveryServices {
    fun buildVideoService(config: AaServiceDiscovery.Config): ByteArray {
        val videoConfig = AaProtobuf.Writer()
            .int(1, config.resolution.protocolValue) // codec_resolution
            .int(2, config.frameRate)                // frame_rate
            .int(3, config.widthMargin)              // width_margin
            .int(4, config.heightMargin)             // height_margin
            .int(5, config.density)                  // density
            .int(10, AaServiceDiscovery.CODEC_VIDEO_H264_BP)            // video_codec_type
            .build()

        // openauto's VideoMediaSinkService::fillFeatures() sets available_type
        // to MEDIA_CODEC_VIDEO_H264_BP and available_while_in_call=true on a
        // *video* sink. Our earlier MEDIA_CODEC_AUDIO_PCM there was wrong and
        // is the likely reason the phone dropped us right after discovery.
        val mediaSink = AaProtobuf.Writer()
            .int(1, AaServiceDiscovery.CODEC_VIDEO_H264_BP)             // available_type
            .bool(5, true)                           // available_while_in_call
            .message(4, videoConfig)                 // video_configs (repeated)
            .build()

        return AaProtobuf.Writer()
            .int(1, AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO)        // id (required)
            .message(3, mediaSink)                   // media_sink_service
            .build()
    }

    fun buildAudioService(config: AaServiceDiscovery.Config): ByteArray {
        // AudioConfiguration: sampling_rate=1, number_of_bits=2,
        // number_of_channels=3 (all required). AudioStreamType: MEDIA=3.
        // openauto registers media/guidance/system/telephony audio sinks; the
        // phone's endpoint start failed with only video+input, so start with
        // the media sink (48 kHz / 16-bit / stereo, AAC-LC).
        // phoneMediaAudio: headunit-revived's loopback mode declares only SYSTEM (PCM 16 kHz mono),
        // and AA then plays media on the phone (headswap docs/aa-headunit.md section 3.2).
        val audioConfig = AaProtobuf.Writer()
            .int(1, if (config.phoneMediaAudio) 16_000 else 48_000)   // sampling_rate
            .int(2, 16)                                                // number_of_bits
            .int(3, if (config.phoneMediaAudio) 1 else 2)              // number_of_channels
            .build()

        val audioSink = AaProtobuf.Writer()
            .int(
                1, // available_type
                if (config.phoneMediaAudio) {
                    AaServiceDiscovery.CODEC_AUDIO_PCM
                } else {
                    AaServiceDiscovery.CODEC_AUDIO_AAC_LC
                },
            )
            .int(
                2, // audio_type
                if (config.phoneMediaAudio) {
                    AaServiceDiscovery.AUDIO_STREAM_SYSTEM
                } else {
                    AaServiceDiscovery.AUDIO_STREAM_MEDIA
                },
            )
            .message(3, audioConfig)       // audio_configs (repeated)
            .build()

        return AaProtobuf.Writer()
            .int(1, AaServiceDiscovery.CHANNEL_MEDIA_SINK_MEDIA_AUDIO)
            .message(3, audioSink)         // media_sink_service
            .build()
    }

    fun buildInputService(config: AaServiceDiscovery.Config): ByteArray {
        val touchscreen = AaProtobuf.Writer()
            .int(1, config.touchWidth)
            .int(2, config.touchHeight)
            .build()

        val inputSource = AaProtobuf.Writer()
            .message(2, touchscreen)                 // touchscreen (repeated)
            .build()

        return AaProtobuf.Writer()
            .int(1, AaServiceDiscovery.CHANNEL_INPUT_SOURCE)            // id (required)
            .message(4, inputSource)                 // input_source_service
            .build()
    }

    fun buildSensorService(): ByteArray {
        // SensorSourceService.sensors (field 1, repeated Sensor{sensor_type=1
        // required}). openauto's SensorService::fillFeatures() advertises
        // exactly these three (driving status, location, night mode); matched
        // byte-for-byte rather than left empty, since it's cheap and this is a
        // known-good reference.
        return AaProtobuf.Writer()
            .int(1, AaServiceDiscovery.CHANNEL_SENSOR)
            .message(
                2,
                AaProtobuf.Writer()
                    .message(1, AaProtobuf.Writer().int(1, AaServiceDiscovery.SENSOR_DRIVING_STATUS_DATA).build())
                    .message(1, AaProtobuf.Writer().int(1, AaServiceDiscovery.SENSOR_LOCATION).build())
                    .message(1, AaProtobuf.Writer().int(1, AaServiceDiscovery.SENSOR_NIGHT_MODE).build())
                    .build(),
            )
            .build()
    }

    fun buildMicrophoneService(): ByteArray {
        // MediaSourceService (microphone, channel 9): available_type=1,
        // audio_config=2 {sampling_rate, number_of_bits, number_of_channels},
        // available_while_in_call=3. openauto's MediaSourceService::
        // fillFeatures() always fills audio_config from its real input device
        // -- an EMPTY body here (no codec, no config) is almost certainly why
        // CAR.SERVICE logged "Critical error 2 detail: 24 msg: No audio/mic"
        // immediately before the phone disconnected. 16 kHz/16-bit/mono is the
        // standard AA mic format (aasdk/openauto default input config).
        val micAudioConfig = AaProtobuf.Writer()
            .int(1, 16_000)   // sampling_rate
            .int(2, 16)       // number_of_bits
            .int(3, 1)        // number_of_channels
            .build()
        val micService = AaProtobuf.Writer()
            .int(1, AaServiceDiscovery.CODEC_AUDIO_PCM)      // available_type
            .message(2, micAudioConfig)   // audio_config
            .build()
        return AaProtobuf.Writer()
            .int(1, AaServiceDiscovery.CHANNEL_MEDIA_SOURCE_MICROPHONE)
            .message(5, micService)       // media_source_service
            .build()
    }

    /** Remaining services openauto registers: no required fields, so an empty body is valid. */
    fun buildExtraServices(): List<ByteArray> {
        // Skipped on purpose: bluetooth (required car_address),
        // navigation_status (required interval + cluster type) -- nothing to
        // guess about those yet.
        val extraServiceDefinitions = listOf(
            AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS to 9,   // media_playback_service
            AaServiceDiscovery.CHANNEL_PHONE_STATUS to 10,           // phone_status_service
            AaServiceDiscovery.CHANNEL_MEDIA_BROWSER to 11,          // media_browser_service
            AaServiceDiscovery.CHANNEL_GENERIC_NOTIFICATION to 13,   // generic_notification_service
            AaServiceDiscovery.CHANNEL_WIFI_PROJECTION to 14,        // wifi_projection_service
        )
        return extraServiceDefinitions.map { (channel, field) ->
            AaProtobuf.Writer()
                .int(1, channel)
                .message(field, ByteArray(0))
                .build()
        }
    }

    fun buildVendorService(config: AaServiceDiscovery.Config): ByteArray {
        val vendorExtension = AaProtobuf.Writer()
            .string(1, config.displayName)   // VendorExtensionService.name (required)
            .build()

        return AaProtobuf.Writer()
            .int(1, AaServiceDiscovery.CHANNEL_VENDOR_EXTENSION)
            .message(12, vendorExtension)
            .build()
    }

    fun buildConnectionConfig(): ByteArray {
        // ConnectionConfiguration.ping_configuration -- values copied from
        // openauto's AndroidAutoEntity::onServiceDiscoveryRequest(), which is a
        // known-good head unit: tracked=5, timeout=3000ms, interval=1000ms,
        // high-latency threshold=200ms. The phone appears to need this block;
        // without it our earlier 46-byte response was rejected with an EOF.
        val ping = AaProtobuf.Writer()
            .int(1, 3000)   // timeout_ms
            .int(2, 1000)   // interval_ms
            .int(3, 200)    // high_latency_threshold_ms
            .int(4, 5)      // tracked_ping_count
            .build()
        return AaProtobuf.Writer()
            .message(1, ping) // ping_configuration
            .build()
    }

    fun buildHeadUnitInfo(): ByteArray = AaProtobuf.Writer()
        .string(1, "AA Bridge")   // make
        .string(2, "Universal")   // model
        .string(3, "2026")        // year
        .string(4, "caraalink")   // vehicle_id
        .string(5, "AA Bridge")   // head_unit_make
        .string(6, "AA Bridge")   // head_unit_model
        .string(7, "1")           // head_unit_software_build
        .string(8, "0.1.0")       // head_unit_software_version
        .build()
}
