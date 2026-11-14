#include <fcntl.h>
#include <dirent.h>
#include <fnmatch.h>
#include <sys/ioctl.h>
#include <unistd.h>
#include <algorithm>
#include <cerrno>
#include <cstdint>
#include <cstring>
#include <iostream>
#include <iomanip>
#include <sstream>
#include <string>
#include <vector>
#include <drm/drm.h>
#include <drm/drm_mode.h>

static uint64_t Ptr(const void *p) {
  return reinterpret_cast<uint64_t>(p);
}

static std::string ErrnoString(int e) {
  return std::string(strerror(e)) + " (" + std::to_string(e) + ")";
}

static const char *ConnectionName(uint32_t connection) {
  switch (connection) {
    case 1:
      return "connected";
    case 2:
      return "disconnected";
    case 3:
      return "unknown";
    default:
      return "invalid";
  }
}

static const char *ConnectorTypeName(uint32_t type) {
  switch (type) {
    case 10:
      return "DP";
    case 11:
      return "HDMI-A";
    case 12:
      return "HDMI-B";
    case 14:
      return "eDP";
    case 15:
      return "Virtual";
    case 16:
      return "DSI";
    default:
      return "Unknown";
  }
}

static bool IsLikelyExternalConnector(uint32_t type) {
  return type == 10 || type == 11 || type == 12 || type == 14;
}

static std::string JsonEscape(const std::string &value) {
  std::ostringstream out;
  for (char c : value) {
    switch (c) {
      case '\\':
        out << "\\\\";
        break;
      case '"':
        out << "\\\"";
        break;
      case '\n':
        out << "\\n";
        break;
      case '\r':
        out << "\\r";
        break;
      case '\t':
        out << "\\t";
        break;
      default:
        if (static_cast<unsigned char>(c) < 0x20) {
          out << "\\u" << std::hex << std::setw(4) << std::setfill('0')
              << static_cast<int>(static_cast<unsigned char>(c)) << std::dec;
        } else {
          out << c;
        }
    }
  }
  return out.str();
}

static void EmitStringArray(std::ostream &out,
                            const std::vector<std::string> &values) {
  out << "[";
  for (size_t i = 0; i < values.size(); ++i) {
    if (i) out << ",";
    out << "\"" << JsonEscape(values[i]) << "\"";
  }
  out << "]";
}

static uint32_t ModeSelectorFromFlags(uint32_t flags) {
  return flags & 0xf;
}

static bool EmitDrmCard(std::ostream &out, const char *path) {
  out << "{";
  int fd = open(path, O_RDWR | O_CLOEXEC);
  if (fd < 0) {
    out << "\"ok\":false,\"path\":\"" << path << "\",\"error\":\""
        << JsonEscape(ErrnoString(errno)) << "\",\"connectors\":[]}";
    return false;
  }

  drm_mode_card_res res = {};
  if (ioctl(fd, DRM_IOCTL_MODE_GETRESOURCES, &res) != 0) {
    int saved_errno = errno;
    close(fd);
    out << "\"ok\":false,\"path\":\"" << path
        << "\",\"error\":\"GETRESOURCES probe failed: "
        << JsonEscape(ErrnoString(saved_errno)) << "\",\"connectors\":[]}";
    return false;
  }

  std::vector<uint32_t> crtcs(res.count_crtcs);
  std::vector<uint32_t> connectors(res.count_connectors);
  std::vector<uint32_t> encoders(res.count_encoders);
  res.crtc_id_ptr = crtcs.empty() ? 0 : Ptr(crtcs.data());
  res.connector_id_ptr = connectors.empty() ? 0 : Ptr(connectors.data());
  res.encoder_id_ptr = encoders.empty() ? 0 : Ptr(encoders.data());
  if (ioctl(fd, DRM_IOCTL_MODE_GETRESOURCES, &res) != 0) {
    int saved_errno = errno;
    close(fd);
    out << "\"ok\":false,\"path\":\"" << path
        << "\",\"error\":\"GETRESOURCES fill failed: "
        << JsonEscape(ErrnoString(saved_errno)) << "\",\"connectors\":[]}";
    return false;
  }

  out << "\"ok\":true,\"path\":\"" << path << "\",\"connectors\":[";
  bool first_connector = true;
  for (uint32_t connector_id : connectors) {
    drm_mode_get_connector conn = {};
    conn.connector_id = connector_id;
    if (ioctl(fd, DRM_IOCTL_MODE_GETCONNECTOR, &conn) != 0) {
      if (!first_connector) out << ",";
      first_connector = false;
      out << "{\"card\":\"" << JsonEscape(path) << "\",\"id\":" << connector_id << ",\"err\":\""
          << JsonEscape(ErrnoString(errno)) << "\",\"modes\":[]}";
      continue;
    }

    std::vector<drm_mode_modeinfo> modes(conn.count_modes);
    std::vector<uint32_t> encoders(conn.count_encoders);
    std::vector<uint32_t> props(conn.count_props);
    std::vector<uint64_t> prop_values(conn.count_props);
    conn.modes_ptr = modes.empty() ? 0 : Ptr(modes.data());
    conn.encoders_ptr = encoders.empty() ? 0 : Ptr(encoders.data());
    conn.props_ptr = props.empty() ? 0 : Ptr(props.data());
    conn.prop_values_ptr = prop_values.empty() ? 0 : Ptr(prop_values.data());
    if (ioctl(fd, DRM_IOCTL_MODE_GETCONNECTOR, &conn) != 0) {
      if (!first_connector) out << ",";
      first_connector = false;
      out << "{\"card\":\"" << JsonEscape(path) << "\",\"id\":" << connector_id << ",\"err\":\""
          << JsonEscape(ErrnoString(errno)) << "\",\"modes\":[]}";
      continue;
    }

    if (!first_connector) out << ",";
    first_connector = false;
    std::string label = std::string(ConnectorTypeName(conn.connector_type)) +
                        "-" + std::to_string(conn.connector_type_id);
    out << "{\"card\":\"" << JsonEscape(path) << "\",\"id\":" << connector_id << ",\"name\":\""
        << JsonEscape(label) << "\",\"type\":" << conn.connector_type
        << ",\"typeId\":" << conn.connector_type_id << ",\"connection\":\""
        << ConnectionName(conn.connection) << "\",\"external\":"
        << (IsLikelyExternalConnector(conn.connector_type) ? "true" : "false")
        << ",\"encoder\":" << conn.encoder_id << ",\"modes\":[";
    for (uint32_t i = 0; i < conn.count_modes && i < modes.size(); ++i) {
      const drm_mode_modeinfo &mode = modes[i];
      if (i) out << ",";
      out << "{\"index\":" << i << ",\"name\":\""
          << JsonEscape(mode.name) << "\",\"width\":" << mode.hdisplay
          << ",\"height\":" << mode.vdisplay
          << ",\"refresh\":" << mode.vrefresh
          << ",\"clock\":" << mode.clock << ",\"flags\":" << mode.flags
          << ",\"type\":" << mode.type << ",\"selector\":"
          << ModeSelectorFromFlags(mode.flags) << "}";
    }
    out << "]";
    drm_mode_get_encoder encoder = {};
    encoder.encoder_id = conn.encoder_id;
    if (conn.encoder_id && ioctl(fd, DRM_IOCTL_MODE_GETENCODER, &encoder) == 0) {
      drm_mode_crtc crtc = {};
      crtc.crtc_id = encoder.crtc_id;
      if (encoder.crtc_id && ioctl(fd, DRM_IOCTL_MODE_GETCRTC, &crtc) == 0 && crtc.mode_valid) {
        out << ",\"activeMode\":{\"crtc\":" << crtc.crtc_id
            << ",\"width\":" << crtc.mode.hdisplay
            << ",\"height\":" << crtc.mode.vdisplay
            << ",\"refresh\":" << crtc.mode.vrefresh
            << ",\"clock\":" << crtc.mode.clock << "}";
      }
    }
    out << "}";
  }
  out << "]}";
  close(fd);
  return true;
}


static std::vector<std::string> GlobPaths(const char *pattern) {
  std::string full(pattern);
  size_t slash = full.rfind('/');
  std::string directory = full.substr(0, slash);
  std::string name_pattern = full.substr(slash + 1);
  std::vector<std::string> result;
  DIR *dir = opendir(directory.c_str());
  if (!dir) return result;
  while (dirent *entry = readdir(dir)) {
    if (fnmatch(name_pattern.c_str(), entry->d_name, 0) == 0) {
      result.push_back(directory + "/" + entry->d_name);
    }
  }
  closedir(dir);
  std::sort(result.begin(), result.end());
  return result;
}

static bool ContainsProperty(const std::string &path, const std::string &property) {
  int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC);
  if (fd < 0) return false;
  char buffer[65536];
  std::string pending;
  ssize_t count;
  bool found = false;
  while ((count = read(fd, buffer, sizeof(buffer))) > 0) {
    pending.append(buffer, static_cast<size_t>(count));
    if (pending.find(property) != std::string::npos) { found = true; break; }
    if (pending.size() >= property.size()) pending.erase(0, pending.size() - property.size() + 1);
  }
  close(fd);
  return found;
}

static void EmitCapabilities(std::ostream &out) {
  std::vector<std::string> consumers;
  const char *patterns[] = {"/vendor/bin/hw/*composer*", "/vendor/lib64/*sdm*.so",
      "/vendor/lib64/*hwc*.so", "/vendor/lib64/hw/*composer*.so",
      "/system_ext/lib64/*sdm*.so", "/system_ext/bin/hw/*composer*"};
  for (const char *pattern : patterns) {
    for (const auto &path : GlobPaths(pattern)) {
      if (ContainsProperty(path, "vendor.display.hdmi_cfg_idx")) consumers.push_back(path);
    }
  }
  out << "\"capabilities\":{\"qualcommModeOverride\":" << (consumers.empty() ? "false" : "true")
      << ",\"propertyConsumers\":";
  EmitStringArray(out, consumers);
  out << ",\"mediatekModeOverride\":"
      << (ContainsProperty("/vendor/lib64/hw/hwcomposer.mtk_common.so",
                           "persist.vendor.hwcomposer.boot_display_config.display_") ? "true" : "false") << "}";
}

static void EmitDrmDiagnostics(std::ostream &out) {
  std::ostringstream cards;
  std::vector<std::string> available;
  bool first = true;
  for (const auto &path : GlobPaths("/dev/dri/card[0-9]*")) {
    if (!first) cards << ",";
    first = false;
    if (EmitDrmCard(cards, path.c_str())) available.push_back(path);
  }
  out << "\"drm\":{\"ok\":" << (available.empty() ? "false" : "true") << ",\"path\":\"";
  for (size_t i = 0; i < available.size(); ++i) {
    if (i) out << ",";
    out << JsonEscape(available[i]);
  }
  out << "\",\"cards\":[" << cards.str() << "]";
  if (available.empty()) out << ",\"error\":\"No readable DRM mode-setting card\"";
  out << "}";
}

int main(int argc, char **argv) {
  if (argc != 2 || std::string(argv[1]) != "drm") {
    std::cout << "{\"ok\":false,\"error\":\"usage: display-probe drm\"}\n";
    return 2;
  }
  std::cout << "{\"ok\":true,";
  EmitDrmDiagnostics(std::cout);
  std::cout << ",";
  EmitCapabilities(std::cout);
  std::cout << "}\n";
  return 0;
}
