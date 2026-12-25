class LectureModel {
  final String id;
  final String title;
  final String courseCode;
  final String courseName;
  final String date;
  final String time;
  final String startTime;
  final String endTime;
  final String room;
  final String status;
  final String topic;
  final String? materialsUrl;
  final String? instructorName;
  final String? semester;
  final String? sessionType;
  final String? meetLink;

  LectureModel({
    required this.id,
    required this.title,
    required this.courseCode,
    required this.courseName,
    required this.date,
    required this.time,
    this.startTime = '',
    this.endTime = '',
    required this.room,
    this.status = 'Upcoming',
    required this.topic,
    this.materialsUrl,
    this.instructorName,
    this.semester,
    this.sessionType,
    this.meetLink,
  });

  factory LectureModel.fromJson(Map<String, dynamic> json) {
    final start = json['startTime']?.toString() ?? '';
    final end = json['endTime']?.toString() ?? '';
    final displayTime = json['time']?.toString() ??
        (start.isNotEmpty && end.isNotEmpty ? '$start - $end' : start);
    return LectureModel(
      id: json['id']?.toString() ?? '',
      title: json['title']?.toString() ?? '',
      courseCode: json['courseCode']?.toString() ?? '',
      courseName: (json['courseName'] ?? json['subject'])?.toString() ?? '',
      date: (json['classDate'] ?? json['date'])?.toString() ?? '',
      time: displayTime,
      startTime: start,
      endTime: end,
      room: json['room']?.toString() ?? '',
      status: json['status']?.toString() ?? 'Upcoming',
      topic: (json['topic'] ?? json['description'])?.toString() ?? '',
      materialsUrl: json['materialsUrl']?.toString(),
      instructorName: json['instructorName']?.toString(),
      semester: json['semester']?.toString(),
      sessionType: json['sessionType']?.toString(),
      meetLink: (json['googleMeetUrl'] ?? json['meetLink'])?.toString(),
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'title': title,
      'courseCode': courseCode,
      'courseName': courseName,
      'date': date,
      'classDate': date,
      'time': time,
      'startTime': startTime,
      'endTime': endTime,
      'room': room,
      'status': status,
      'topic': topic,
      'materialsUrl': materialsUrl,
      'instructorName': instructorName,
      'semester': semester,
      'sessionType': sessionType,
      'meetLink': meetLink,
    };
  }
}
