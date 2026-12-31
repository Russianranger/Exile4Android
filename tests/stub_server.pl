#!/usr/bin/perl
# Stands in for one server in tests of server_session.sh: prints its real start and stop lines, or misbehaves.
# Perl, because a minimal Debian guest has it and nothing else that can listen on a port.
use strict;
use warnings;
use Socket;

$| = 1;
my $name = shift;
# The patch program is also the tool that refreshes the checksum of the game's archive, for the game to compare.
if (@ARGV && $ARGV[0] eq 'root-hash') {
    exit $ENV{STUB_HASH} if $ENV{STUB_HASH};
    if (-e 'data/client-constants.json' && open(my $in, '<:raw', "$ARGV[1]/Content.ggpk")) {
        my ($root, $hash) = ("\0" x 8, '');
        seek($in, 12, 0);
        read($in, $root, 8);
        seek($in, unpack('Q<', $root) + 16, 0);
        read($in, $hash, 32);
        open(my $out, '>', 'data/client-constants.json') or exit 1;
        print $out '{"HncMask":"00","GgpkRootHash":"', uc(unpack('H*', $hash)), "\"}\n";
    }
    exit 0;
}
if (@ARGV && $ARGV[0] eq 'passwd') {
    exit 1 if length($ARGV[2]) < 4;
    open(my $out, '>', 'data/password') or exit 1;
    print $out "$ARGV[1] $ARGV[2]\n";
    exit 0;
}
my $how = $ENV{'STUB_' . uc $name} // 'ok';
my ($web, $door);
sub say_line { print "12:00:00.000 [$name] $_[0]\n" }
# Something happens to the characters in every session.
sub progress {
    return unless $name eq 'gateway' && -s 'data/characters.db';
    system('sqlite3', 'data/characters.db', "INSERT INTO sessions VALUES('$_[0]')");
}
# What the real server keeps when a player says /bug. It writes here whether it has been told to send nothing.
sub report {
    my $folder = $ENV{LOCALEXILE_BUG_REPORTS_DIR} // 'bug-reports';
    mkdir $folder;
    open(my $out, '>', "$folder/br-20261231-120000-a4f9.json") or return;
    print $out "relay $ENV{LOCALEXILE_BUG_RELAY_URL}, confirm $ENV{LOCALEXILE_BUG_REQUIRE_CONFIRM}\n";
}

$SIG{INT} = sub {
    return if $how eq 'deaf';
    if ($name eq 'gateway') {
        say_line('items of Someone not saved yet: disk full') if $how eq 'partly';
        if ($how eq 'unsaved') { say_line('unsaved progress not saved (the Gateway stopped): IOException: disk full') }
        elsif ($how ne 'silent') { progress('saved'); say_line('unsaved progress saved (the Gateway stopped)') }
    }
    exit 0;
};
exit 42 if $how eq 'crash';
sleep 60 if $how eq 'mute';
sleep 2 if $how eq 'late';
if ($name eq 'auth') {
    say_line('instance control on 127.0.0.1:20495');
    say_line('login server on tcp/20493');
} elsif ($name eq 'patch') {
    if ($how ne 'noweb') {
        socket($web, PF_INET, SOCK_STREAM, 0) or die "socket: $!";
        setsockopt($web, SOL_SOCKET, SO_REUSEADDR, 1);
        bind($web, sockaddr_in(18080, INADDR_LOOPBACK)) or die "bind: $!";
        listen($web, 5) or die "listen: $!";
    }
    say_line('patching protocol on tcp/12995, web root=http://127.0.0.1:18080/');
} else {
    progress('played');
    report();
    if (socket($door, PF_INET, SOCK_STREAM, 0)) {
        setsockopt($door, SOL_SOCKET, SO_REUSEADDR, 1);
        bind($door, sockaddr_in(6112, INADDR_LOOPBACK)) && listen($door, 5) or undef $door;
    }
    print "12:00:00.000 [modules] loaded Game 1.0.0 (feature, 428 hook(s))\n";
    say_line('listening on 127.0.0.1:6112');
    say_line('attached to Auth control channel');
    # Real lines of a session that goes well in the end.
    if ($how eq 'chatty') {
        say_line('Someone: bind skill 41 to slot 3 (unknown, not saved)');
        say_line('checkpoint of Someone failed: database is locked');
    }
    # A fight, and then peace.
    if ($how eq 'busy') { my $end = time + 8; 1 while time < $end }
}
# Whoever connects to the game server is a player, for as long as he stays.
while ($door) {
    accept(my $player, $door) or next;
    say_line('127.0.0.1:50000 ticket 0x0000abcd: Someone → instance 1, 1_1_town');
    1 while sysread($player, my $word, 100);
    say_line('DISCONNECT 127.0.0.1:50000 total=1 after 9.0 s: quit');
}
sleep 1 while 1;
