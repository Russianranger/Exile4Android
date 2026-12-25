#!/usr/bin/perl
# Stands in for one server in tests of server_session.sh: prints its real start and stop lines, or misbehaves.
# Perl, because a minimal Debian guest has it and nothing else that can listen on a port.
use strict;
use warnings;
use Socket;

$| = 1;
my $name = shift;
# The patch program is also the tool that refreshes the checksum of the game's archive, and shows or restores its login list.
exit($ENV{STUB_HASH} // 0) if @ARGV && $ARGV[0] eq 'root-hash';
if (@ARGV && $ARGV[0] eq 'passwd') {
    exit 1 if length($ARGV[2]) < 4;
    open(my $out, '>', 'data/password') or exit 1;
    print $out "$ARGV[1] $ARGV[2]\n";
    exit 0;
}
if (@ARGV && $ARGV[0] eq 'gateway') {
    my $broken = $ENV{STUB_LIST} // '';   # "unreadable" or "fixed"
    exit 1 if $broken eq 'unreadable';
    my $archive = "$ARGV[1]/Content.ggpk";
    open(my $in, '<', $archive) or exit 1;
    my @rows = <$in>;
    if (($ARGV[2] // '') eq '--restore') {
        exit 1 if $broken eq 'fixed';
        open(my $kept, '<', 'data/gateway_list.original.txt') or exit 1;
        my @original = <$kept>;
        @rows = ((grep { !/;/ } @rows), @original);
        open(my $out, '>', $archive) or exit 1;
        print $out @rows;
        close($out) or exit 1;
    }
    print grep { /;/ } @rows;
    exit 0;
}
my $how = $ENV{'STUB_' . uc $name} // 'ok';
my $web;
sub say_line { print "12:00:00.000 [$name] $_[0]\n" }
# Something happens to the characters in every session.
sub progress {
    return unless $name eq 'gateway' && -s 'data/characters.db';
    open(my $out, '>>', 'data/characters.db') or return;
    print $out "$_[0]\n";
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
    print "12:00:00.000 [modules] loaded Game 1.0.0 (feature, 428 hook(s))\n";
    say_line('listening on 127.0.0.1:6112');
    say_line('attached to Auth control channel');
    # Real lines of a session that goes well in the end.
    if ($how eq 'chatty') {
        say_line('Someone: bind skill 41 to slot 3 (unknown, not saved)');
        say_line('checkpoint of Someone failed: database is locked');
    }
}
sleep 1 while 1;
