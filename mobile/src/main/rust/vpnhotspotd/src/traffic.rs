use std::collections::{HashMap, HashSet};
use std::io;
use std::net::Ipv6Addr;

use crate::firewall::{self, IptablesTarget};
use crate::report;
use vpnhotspotd::shared::ipv4_forward_counter::{
    parse_ipv4_forward_counter_line, Ipv4ForwardCounter, Ipv4ForwardKey,
};
use vpnhotspotd::shared::model::SessionConfig;
use vpnhotspotd::shared::proto::daemon;

pub(crate) async fn read_counters(
    configs: &[SessionConfig],
) -> io::Result<Vec<daemon::TrafficCounter>> {
    let has_ipv4 = !configs.iter().all(|config| config.disable_ipv4);
    let has_ipv6 = configs.iter().any(|config| config.routed_ipv6_prefix.is_some());
    if !has_ipv4 && !has_ipv6 {
        return Ok(Vec::new());
    }

    let mut result = Vec::new();

    // 1. IPv4 Counters
    if has_ipv4 {
        let client_macs_v4 = client_macs(configs);
        if !client_macs_v4.is_empty() {
            let mut counters = HashMap::new();
            firewall::restore_stdout_lines(
                IptablesTarget::Ipv4,
                "*filter\n-nvx -L vpnhotspot_stats\nCOMMIT\n",
                |line| {
                    if !is_counter_line(line) {
                        return;
                    }
                    let Some(line) = (match parse_ipv4_forward_counter_line(line) {
                        Ok(line) => line,
                        Err(e) => {
                            report::stdout!("{e}");
                            None
                        }
                    }) else {
                        return;
                    };
                    let Some(mac) = client_macs_v4.get(&line.key) else {
                        return;
                    };
                    let counter = counters
                        .entry(line.key)
                        .or_insert_with(|| Ipv4ForwardCounter::new(*mac));
                    counter.update_if_missing(line.direction, line.packets, line.bytes);
                },
            )
            .await?;
            result.extend(
                counters
                    .into_iter()
                    .filter_map(|(key, counter)| counter.into_proto(key)),
            );
        }
    }

    // 2. IPv6 Counters
    if has_ipv6 {
        let mut client_macs_v6: HashMap<(String, Ipv6Addr), [u8; 6]> = HashMap::new();
        let mut known_downstream_macs: HashMap<String, HashSet<[u8; 6]>> = HashMap::new();
        for config in configs {
            if config.routed_ipv6_prefix.is_none() {
                continue;
            }
            let mac_set = known_downstream_macs.entry(config.downstream.clone()).or_default();
            for client in &config.clients {
                mac_set.insert(client.mac);
                for address in &client.ipv6 {
                    client_macs_v6.insert((config.downstream.clone(), *address), client.mac);
                }
            }
        }
        if !known_downstream_macs.is_empty() {
            struct V6Counter {
                mac: [u8; 6],
                sent_packets: u64,
                sent_bytes: u64,
                received_packets: u64,
                received_bytes: u64,
            }
            let mut counters: HashMap<(String, Ipv6Addr), V6Counter> = HashMap::new();
            firewall::restore_stdout_lines(
                IptablesTarget::Ipv6,
                "*filter\n-nvx -L vpnhotspot_stats\nCOMMIT\n",
                |line| {
                    if !is_counter_line(line) {
                        return;
                    }
                    let mut cols = line.split_whitespace();
                    let Some(pkts_s) = cols.next() else { return; };
                    let Some(bytes_s) = cols.next() else { return; };
                    let Some(target) = cols.next() else { return; };
                    if target != "ACCEPT" {
                        return;
                    }
                    let Some(_) = cols.next() else { return; }; // prot
                    let Some(_) = cols.next() else { return; }; // opt
                    let Some(input) = cols.next() else { return; };
                    let Some(output) = cols.next() else { return; };
                    let Some(source) = cols.next() else { return; };
                    let Some(dest) = cols.next() else { return; };

                    let Ok(packets) = pkts_s.parse::<u64>() else { return; };
                    let Ok(bytes) = bytes_s.parse::<u64>() else { return; };

                    let is_anywhere = |s: &str| matches!(s, "::/0" | "anywhere" | "default" | "::");
                    let is_received = is_anywhere(source);
                    let is_sent = is_anywhere(dest);
                    if is_received == is_sent {
                        return;
                    }

                    let addr_str = if is_received { dest } else { source };
                    let clean_addr = addr_str.split("/").next().unwrap_or(addr_str);
                    let Ok(addr) = clean_addr.parse::<Ipv6Addr>() else { return; };
                    let downstream = (if is_received { output } else { input }).to_string();

                    // Search trailing tokens for an optional "MAC <hwaddr>" match
                    let mut rule_mac = None;
                    while let Some(tok) = cols.next() {
                        if tok == "MAC" {
                            if let Some(mac_str) = cols.next() {
                                rule_mac = parse_mac(mac_str);
                            }
                            break;
                        }
                    }

                    let key = (downstream, addr);
                    let mac = match client_macs_v6.get(&key).copied() {
                        Some(m) => m,
                        None => {
                            if let Some(m) = rule_mac {
                                if known_downstream_macs.get(&key.0).is_some_and(|set| set.contains(&m)) {
                                    client_macs_v6.insert(key.clone(), m);
                                    m
                                } else {
                                    return;
                                }
                            } else {
                                return;
                            }
                        }
                    };
                    let counter = counters.entry(key).or_insert_with(|| V6Counter {
                        mac,
                        sent_packets: 0,
                        sent_bytes: 0,
                        received_packets: 0,
                        received_bytes: 0,
                    });
                    if is_sent {
                        if counter.sent_packets == 0 {
                            counter.sent_packets = packets;
                            counter.sent_bytes = bytes;
                        }
                    } else {
                        if counter.received_packets == 0 {
                            counter.received_packets = packets;
                            counter.received_bytes = bytes;
                        }
                    }
                },
            )
            .await?;

            for ((downstream, addr), c) in counters {
                result.push(daemon::TrafficCounter {
                    mac: c.mac.to_vec(),
                    downstream,
                    source: Some(daemon::TrafficCounterSource {
                        source: Some(daemon::traffic_counter_source::Source::Ipv6ForwardAddress(
                            addr.octets().to_vec(),
                        )),
                    }),
                    sent_packets: c.sent_packets,
                    sent_bytes: c.sent_bytes,
                    received_packets: c.received_packets,
                    received_bytes: c.received_bytes,
                    generation: 0,
                });
            }
        }
    }

    Ok(result)
}

fn is_counter_line(line: &str) -> bool {
    let mut columns = line.split_whitespace();
    columns
        .next()
        .is_some_and(|value| value.parse::<u64>().is_ok())
        && columns
            .next()
            .is_some_and(|value| value.parse::<u64>().is_ok())
}

fn parse_mac(s: &str) -> Option<[u8; 6]> {
    let mut bytes = [0u8; 6];
    let mut parts = s.split(':');
    for b in &mut bytes {
        *b = u8::from_str_radix(parts.next()?, 16).ok()?;
    }
    if parts.next().is_none() {
        Some(bytes)
    } else {
        None
    }
}

fn client_macs(configs: &[SessionConfig]) -> HashMap<Ipv4ForwardKey, [u8; 6]> {
    let mut result = HashMap::new();
    for config in configs {
        for client in &config.clients {
            for address in &client.ipv4 {
                result.insert(
                    Ipv4ForwardKey {
                        downstream: config.downstream.clone(),
                        address: *address,
                    },
                    client.mac,
                );
            }
        }
    }
    result
}
