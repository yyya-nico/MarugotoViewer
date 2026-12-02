package tv.konomi.marugoto;

import java.util.regex.Pattern;

record Connection(String ip, int port, Quality quality) {
    static final int DEFAULT_PORT = 7000;
    private static final Pattern OCTET = Pattern.compile("[0-9]{1,3}");
    private static final Pattern PORT = Pattern.compile("[0-9]{1,5}");

    enum Quality {
        FULL_HD("1080p", 1920, 640), HD("720p", 1280, 426);

        final String label;
        final int width;
        final int tileWidth;

        Quality(String label, int width, int tileWidth) {
            this.label = label;
            this.width = width;
            this.tileWidth = tileWidth;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    static String normalizeIp(String value) {
        String[] parts = value.trim().split("\\.", -1);
        if (parts.length != 4) return null;
        for (int i = 0; i < parts.length; i++) {
            if (!OCTET.matcher(parts[i]).matches()) return null;
            int octet = Integer.parseInt(parts[i]);
            if (octet > 255) return null;
            parts[i] = Integer.toString(octet);
        }
        return parts[0] + "." + parts[1] + "." + parts[2] + "." + parts[3];
    }

    static int parsePort(String value) {
        String input = value.trim();
        if (!PORT.matcher(input).matches()) return -1;
        int port = Integer.parseInt(input);
        return port > 0 && port <= 65535 ? port : -1;
    }

    String origin() {
        return "https://" + ip.replace('.', '-') + ".local.konomi.tv:" + port;
    }

    String playlistUrl() {
        return origin() + "/api/streams/mosaic/" + quality.label + "/hls/master.m3u8";
    }
}
